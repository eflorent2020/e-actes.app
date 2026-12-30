package fr.alex_app.api.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.SignedJWT;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

/** The desktop app's whole journey: consent on the site, code + PKCE + DPoP, refresh rotation, revocation. */
class DesktopAuthorizationTests extends IntegrationTest {

    static final String TOKEN_ENDPOINT = "https://api.test/oauth/token";
    static final String OCR = "https://ocr.alex-app.fr";
    static final String MCP = "https://mcp.alex-app.fr";
    static final String BACKUP = "https://api.alex-app.fr/backup";
    static final String ACCOUNT = "https://api.alex-app.fr/account";

    @Test
    void consentCodeTokenAndRefreshRotation() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "CUSTOMER");
        DesktopApp app = new DesktopApp();

        mvc.perform(postJson("/oauth/authorize/check", request(app, OCR, MCP)).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientName").value("Alex Desktop"))
                .andExpect(jsonPath("$.scopes[0]").value("ocr:convert"))
                .andExpect(jsonPath("$.alreadyConnected").value(false));
        String code = approve(session, app, "MacBook du cabinet", OCR, MCP);

        // first token request without a nonce: the server hands one out
        String nonce = mvc.perform(token(app.proof(TOKEN_ENDPOINT, null), codeForm(app, code, OCR)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("use_dpop_nonce"))
                .andReturn().getResponse().getHeader("DPoP-Nonce");
        MvcResult issued = mvc.perform(token(app.proof(TOKEN_ENDPOINT, nonce), codeForm(app, code, OCR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().exists("DPoP-Nonce"))
                .andExpect(jsonPath("$.token_type").value("DPoP"))
                .andExpect(jsonPath("$.expires_in").value(300))
                .andExpect(jsonPath("$.scope").value("ocr:convert"))
                .andReturn();
        Map<String, Object> body = JSONObjectUtils.parse(issued.getResponse().getContentAsString());
        SignedJWT access = verifiedWithJwks((String) body.get("access_token"));
        assertThat(access.getHeader().getType()).isEqualTo(new JOSEObjectType("at+jwt"));
        assertThat(access.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        var claims = access.getJWTClaimsSet();
        assertThat(claims.getIssuer()).isEqualTo("https://api.test");
        assertThat(claims.getAudience()).containsExactly(OCR);
        assertThat(claims.getStringClaim("client_id")).isEqualTo("alex-desktop");
        assertThat(claims.getStringListClaim("roles")).contains("CUSTOMER");
        assertThat(claims.getJSONObjectClaim("cnf")).containsEntry("jkt", app.jkt());
        assertThat(claims.getExpirationTime().toInstant())
                .isBetween(Instant.now().plusSeconds(290), Instant.now().plusSeconds(310));

        // the code is single use; a second exchange revokes the device it created
        String nonce2 = issued.getResponse().getHeader("DPoP-Nonce");
        mvc.perform(token(app.proof(TOKEN_ENDPOINT, nonce2), codeForm(app, code, OCR)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_grant"));
        assertThat(jdbc.queryForObject("SELECT revoked_reason FROM oauth_grant WHERE dpop_jkt = ?", String.class,
                app.jkt())).isEqualTo("CODE_REUSE");
    }

    @Test
    void refreshRotatesAndAReplayedRefreshTokenRevokesTheDevice() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "FREEBIE");
        DesktopApp app = new DesktopApp();
        Exchange first = exchange(app, approve(session, app, null, OCR, MCP), OCR);

        Exchange second = refresh(app, first.refreshToken(), MCP, first.nonce());
        assertThat(second.status()).isEqualTo(200);
        assertThat(verifiedWithJwks(second.accessToken()).getJWTClaimsSet().getAudience()).containsExactly(MCP);
        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());

        // the first refresh token was rotated: presenting it again means a copy exists -> the device is revoked
        Exchange replay = refresh(app, first.refreshToken(), OCR, second.nonce());
        assertThat(replay.error()).isEqualTo("invalid_grant");
        Exchange afterRevocation = refresh(app, second.refreshToken(), OCR, replay.nonce());
        assertThat(afterRevocation.error()).isEqualTo("invalid_grant");

        mvc.perform(get("/account/devices").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Alex Desktop"))
                .andExpect(jsonPath("$[0].revokedAt").isNotEmpty());
    }

    @Test
    void aDeviceRevokedWithAWipeLearnsItOnItsNextRefreshAndOnlyIt() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "FREEBIE");
        DesktopApp app = new DesktopApp();
        Exchange first = exchange(app, approve(session, app, null, OCR), OCR);
        String grantId = jdbc.queryForObject("SELECT id::text FROM oauth_grant WHERE dpop_jkt = ?", String.class, app.jkt());
        mvc.perform(delete("/account/devices/" + grantId).param("wipe", "true").cookie(session).with(csrf()))
                .andExpect(status().isNoContent());
        // another key presenting the refresh token learns nothing (and revokes nothing more)
        Exchange stranger = refresh(new DesktopApp(), first.refreshToken(), OCR, first.nonce());
        assertThat(stranger.error()).isEqualTo("invalid_grant");
        assertThat(stranger.wipe()).isFalse();
        assertThat(stranger.reason()).isNull();
        Exchange own = refresh(app, first.refreshToken(), OCR, stranger.nonce());
        assertThat(own.error()).isEqualTo("invalid_grant");
        assertThat(own.wipe()).isTrue();
        assertThat(own.reason()).isEqualTo("revoked");
    }

    @Test
    void theDesktopAppMayAskForEveryResourceItUsesTheAccountIncluded() throws Exception {
        // what the plugin asks at sign-in (src/auth/config.ts, SIGN_IN_RESOURCES): refused as a whole if one is not
        // allowed for the client (1.7.0 forgot the account in the client's resources)
        Cookie session = registeredUser(uniqueEmail(), "USER", "FREEBIE");
        DesktopApp app = new DesktopApp();
        Exchange exchanged = exchange(app, approve(session, app, null, OCR, MCP, BACKUP, ACCOUNT), ACCOUNT);
        assertThat(exchanged.status()).isEqualTo(200);
        assertThat(verifiedWithJwks(exchanged.accessToken()).getJWTClaimsSet().getAudience()).containsExactly(ACCOUNT);
        assertThat(verifiedWithJwks(exchanged.accessToken()).getJWTClaimsSet().getStringClaim("scope")).isEqualTo("account:billing");
    }

    @Test
    void consentingAgainWithTheSameKeyRenewsTheGrantInsteadOfAddingADevice() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "CUSTOMER", "BACKUP_BETA");
        DesktopApp app = new DesktopApp();
        Exchange first = exchange(app, approve(session, app, "Poste du cabinet", OCR), OCR);
        String grantId = jdbc.queryForObject("SELECT id::text FROM oauth_grant WHERE dpop_jkt = ?", String.class, app.jkt());
        // 89 days later, the same device approves again, this time with the backup too
        jdbc.update("UPDATE oauth_grant SET expires_at = now() + interval '1 day' WHERE id = ?::uuid", grantId);

        Exchange again = exchange(app, approve(session, app, "Poste du cabinet (renouvelé)", OCR, BACKUP), BACKUP);
        assertThat(again.status()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM oauth_grant WHERE dpop_jkt = ?", Integer.class, app.jkt())).isOne();
        assertThat(verifiedWithJwks(again.accessToken()).getJWTClaimsSet().getStringClaim("sid")).isEqualTo(grantId);
        assertThat(jdbc.queryForObject("SELECT array_to_string(resources, ' ') FROM oauth_grant WHERE id = ?::uuid", String.class, grantId))
                .isEqualTo(BACKUP + " " + OCR);
        assertThat(jdbc.queryForObject("SELECT device_name FROM oauth_grant WHERE id = ?::uuid", String.class, grantId))
                .isEqualTo("Poste du cabinet (renouvelé)");
        assertThat(jdbc.queryForObject("SELECT expires_at > now() + interval '89 days' FROM oauth_grant WHERE id = ?::uuid",
                Boolean.class, grantId)).isTrue();
        // the older refresh chain is gone (not a reuse: the device is not revoked); the new one works for both
        assertThat(refresh(app, first.refreshToken(), OCR, again.nonce()).error()).isEqualTo("invalid_grant");
        assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM oauth_grant WHERE id = ?::uuid", Boolean.class, grantId)).isTrue();
        Exchange ocr = refresh(app, again.refreshToken(), OCR, again.nonce());
        assertThat(ocr.status()).isEqualTo(200);
        assertThat(refresh(app, ocr.refreshToken(), BACKUP, ocr.nonce()).status()).isEqualTo(200);

        // another key is another device; a revoked device that consents again gets a new grant
        DesktopApp other = new DesktopApp();
        exchange(other, approve(session, other, null, OCR), OCR);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT id) FROM oauth_grant WHERE dpop_jkt IN (?, ?)", Integer.class,
                app.jkt(), other.jkt())).isEqualTo(2);
        jdbc.update("UPDATE oauth_grant SET revoked_at = now(), revoked_reason = 'USER' WHERE id = ?::uuid", grantId);
        exchange(app, approve(session, app, null, OCR), OCR);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM oauth_grant WHERE dpop_jkt = ?", Integer.class, app.jkt())).isEqualTo(2);
    }

    @Test
    void aServiceOutsideTheOfferIsApprovedThenUsableOnceTheRoleIsGrantedWithoutANewConsent() throws Exception {
        String email = uniqueEmail();
        Cookie session = registeredUser(email, "USER", "FREEBIE");
        DesktopApp app = new DesktopApp();
        Exchange first = exchange(app, approve(session, app, null, OCR, BACKUP), OCR);
        assertThat(first.status()).isEqualTo(200);
        // not in the offer: no backup token
        Exchange refused = refresh(app, first.refreshToken(), BACKUP, first.nonce());
        assertThat(refused.error()).isEqualTo("invalid_target");
        // the beta is opened to the account: the same device gets backup tokens, no new consent
        jdbc.update("UPDATE app_user SET roles = '{USER,FREEBIE,BACKUP_BETA}' WHERE email = ?", email);
        Exchange ocr = refresh(app, first.refreshToken(), OCR, refused.nonce());
        Exchange backup = refresh(app, ocr.refreshToken(), BACKUP, ocr.nonce());
        assertThat(backup.status()).isEqualTo(200);
        assertThat(verifiedWithJwks(backup.accessToken()).getJWTClaimsSet().getAudience()).containsExactly(BACKUP);
    }

    @Test
    void aRefreshTokenIsUselessWithoutTheDeviceKey() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "CUSTOMER");
        DesktopApp app = new DesktopApp();
        Exchange first = exchange(app, approve(session, app, null, OCR), OCR);

        DesktopApp thief = new DesktopApp();
        Exchange stolen = refresh(thief, first.refreshToken(), OCR, first.nonce());
        assertThat(stolen.error()).isEqualTo("invalid_grant");
        assertThat(jdbc.queryForObject("SELECT revoked_reason FROM oauth_grant WHERE dpop_jkt = ?", String.class,
                app.jkt())).isEqualTo("KEY_MISMATCH");
    }

    @Test
    void aCodeNeedsTheRightVerifierKeyAndResource() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "CUSTOMER");
        DesktopApp app = new DesktopApp();
        String nonce = nonce(app);

        // wrong PKCE verifier: refused, and the code is burnt even for the right verifier afterwards
        String code = approve(session, app, null, OCR);
        Map<String, String> badVerifier = codeForm(app, code, OCR);
        badVerifier.put("code_verifier", "x".repeat(43));
        nonce = expectError(app, badVerifier, nonce, "invalid_grant");
        nonce = expectError(app, codeForm(app, code, OCR), nonce, "invalid_grant");

        // a resource the user did not approve
        nonce = expectError(app, codeForm(app, approve(session, app, null, OCR), MCP), nonce, "invalid_target");

        // a code bound to another key
        DesktopApp other = new DesktopApp();
        String otherNonce = nonce(other);
        mvc.perform(token(other.proof(TOKEN_ENDPOINT, otherNonce), codeForm(app, approve(session, app, null, OCR), OCR)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_grant"));

        // a proof for another URL, or replayed
        String proof = app.proof(TOKEN_ENDPOINT, nonce);
        mvc.perform(token(app.proof("https://evil.test/oauth/token", nonce), codeForm(app, "x".repeat(43), OCR)))
                .andExpect(jsonPath("$.error").value("invalid_dpop_proof"));
        mvc.perform(token(proof, codeForm(app, "x".repeat(43), OCR))).andExpect(jsonPath("$.error").value("invalid_grant"));
        mvc.perform(token(proof, codeForm(app, "x".repeat(43), OCR))).andExpect(jsonPath("$.error").value("invalid_dpop_proof"));
    }

    @Test
    void consentChecksNeverRedirectAndRolesGateTheServices() throws Exception {
        DesktopApp app = new DesktopApp();
        Cookie plainUser = registeredUser(uniqueEmail());
        mvc.perform(postJson("/oauth/authorize/check", request(app, OCR)).cookie(plainUser))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_ALLOWED"));

        Cookie customer = registeredUser(uniqueEmail(), "USER", "FREEBIE");
        mvc.perform(postJson("/oauth/authorize/check", request(app, OCR)
                .replace("http://127.0.0.1:53682/callback", "http://localhost:53682/callback")).cookie(customer))
                .andExpect(status().isBadRequest());
        mvc.perform(postJson("/oauth/authorize/check", request(app, OCR)
                .replace("http://127.0.0.1:53682/callback", "https://evil.test/callback")).cookie(customer))
                .andExpect(status().isBadRequest());
        mvc.perform(postJson("/oauth/authorize/check", request(app, "https://evil.test")).cookie(customer))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_AUTHORIZATION_REQUEST"));
        mvc.perform(postJson("/oauth/authorize/check", request(app, OCR)))
                .andExpect(status().isUnauthorized());

        // the backup is a closed beta: asked alone by a customer without BACKUP_BETA, nothing is included: refused;
        // asked with OCR, it is approved but flagged, and no token is issued for it (below)
        mvc.perform(postJson("/oauth/authorize/check", request(app, BACKUP)).cookie(customer))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_ALLOWED"));
        mvc.perform(postJson("/oauth/authorize/check", request(app, OCR, BACKUP)).cookie(customer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unavailable[0]").value(BACKUP))
                .andExpect(jsonPath("$.unavailable.length()").value(1));
        Cookie beta = registeredUser(uniqueEmail(), "USER", "CUSTOMER", "BACKUP_BETA");
        mvc.perform(postJson("/oauth/authorize/check", request(app, OCR, BACKUP)).cookie(beta))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scopes[1]").value("backup:rw"));

        // denial goes back to the app as access_denied
        String denied = mvc.perform(postJson("/oauth/authorize", decision(app, false, null, OCR)).cookie(customer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Map<String, String> query = callback(denied);
        assertThat(query).containsEntry("error", "access_denied").containsEntry("state", app.state)
                .containsEntry("iss", "https://api.test").doesNotContainKey("code");
    }

    @Test
    void passwordChangeAndSignOutRevokeDevices() throws Exception {
        String email = uniqueEmail();
        Cookie session = registeredUser(email, "USER", "CUSTOMER");
        DesktopApp app = new DesktopApp();
        Exchange first = exchange(app, approve(session, app, null, OCR), OCR);
        mvc.perform(post("/oauth/revoke").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("token", first.refreshToken()).param("client_id", "alex-desktop"))
                .andExpect(status().isOk());
        Exchange signedOut = refresh(app, first.refreshToken(), OCR, first.nonce());
        assertThat(signedOut.error()).isEqualTo("invalid_grant");
        assertThat(signedOut.reason()).isEqualTo("signed_out");

        DesktopApp laptop = new DesktopApp();
        Exchange second = exchange(laptop, approve(session, laptop, null, OCR), OCR);
        String deviceId = jdbc.queryForObject("SELECT id::text FROM oauth_grant WHERE dpop_jkt = ?", String.class,
                laptop.jkt());
        mvc.perform(delete("/account/devices/" + deviceId).cookie(session).with(csrf())).andExpect(status().isNoContent());
        Exchange removed = refresh(laptop, second.refreshToken(), OCR, second.nonce());
        assertThat(removed.error()).isEqualTo("invalid_grant");
        // the device's own key learns why (the plugin tells its user what to do); another key would learn nothing
        assertThat(removed.reason()).isEqualTo("revoked");
    }

    @Test
    void aDeviceInUseStaysConnectedAndAnUnusedOneIsToldItExpired() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "FREEBIE");
        DesktopApp app = new DesktopApp();
        Exchange first = exchange(app, approve(session, app, null, OCR), OCR);
        // created 80 days ago: a refresh moves its expiry 90 days from now (no fixed ceiling)
        jdbc.update("UPDATE oauth_grant SET created_at = now() - interval '80 days', expires_at = now() + interval '10 days' WHERE dpop_jkt = ?",
                app.jkt());
        Exchange second = refresh(app, first.refreshToken(), OCR, first.nonce());
        assertThat(second.status()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT expires_at > now() + interval '89 days' FROM oauth_grant WHERE dpop_jkt = ?",
                Boolean.class, app.jkt())).isTrue();
        // unused too long: told so
        jdbc.update("UPDATE oauth_grant SET expires_at = now() - interval '1 minute' WHERE dpop_jkt = ?", app.jkt());
        Exchange expired = refresh(app, second.refreshToken(), OCR, second.nonce());
        assertThat(expired.error()).isEqualTo("invalid_grant");
        assertThat(expired.reason()).isEqualTo("expired");
    }

    @Test
    void discoveryPublishesMetadataAndOnlyPublicKeys() throws Exception {
        mvc.perform(get("/.well-known/oauth-authorization-server")).andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value("https://api.test"))
                .andExpect(jsonPath("$.token_endpoint").value(TOKEN_ENDPOINT))
                .andExpect(jsonPath("$.code_challenge_methods_supported[0]").value("S256"))
                .andExpect(jsonPath("$.dpop_signing_alg_values_supported[0]").value("ES256"));
        String jwks = mvc.perform(get("/.well-known/jwks.json")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/jwk-set+json"))
                .andReturn().getResponse().getContentAsString();
        JWKSet set = JWKSet.parse(jwks);
        assertThat(set.getKeys()).isNotEmpty().allSatisfy(k -> assertThat(k.isPrivate()).isFalse());
        assertThat(jwks).doesNotContain("\"d\"");
    }

    // ------------------------------------------------------------------ helpers

    record Exchange(int status, String accessToken, String refreshToken, String error, String nonce, boolean wipe,
            String reason) {
    }

    private SignedJWT verifiedWithJwks(String accessToken) throws Exception {
        SignedJWT jwt = SignedJWT.parse(accessToken);
        JWKSet set = JWKSet.parse(mvc.perform(get("/.well-known/jwks.json")).andReturn().getResponse().getContentAsString());
        ECKey key = (ECKey) set.getKeyByKeyId(jwt.getHeader().getKeyID());
        assertThat(jwt.verify(new ECDSAVerifier(key))).isTrue();
        return jwt;
    }

    private String nonce(DesktopApp app) throws Exception {
        return mvc.perform(token(app.proof(TOKEN_ENDPOINT, null), Map.of("grant_type", "refresh_token")))
                .andReturn().getResponse().getHeader("DPoP-Nonce");
    }

    private String expectError(DesktopApp app, Map<String, String> form, String nonce, String error) throws Exception {
        return mvc.perform(token(app.proof(TOKEN_ENDPOINT, nonce), form))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(error))
                .andReturn().getResponse().getHeader("DPoP-Nonce");
    }

    private Exchange exchange(DesktopApp app, String code, String resource) throws Exception {
        return send(app, codeForm(app, code, resource), nonce(app));
    }

    private Exchange refresh(DesktopApp app, String refreshToken, String resource, String nonce) throws Exception {
        Map<String, String> form = new java.util.LinkedHashMap<>(Map.of("grant_type", "refresh_token",
                "refresh_token", refreshToken, "client_id", "alex-desktop", "resource", resource));
        return send(app, form, nonce);
    }

    private Exchange send(DesktopApp app, Map<String, String> form, String nonce) throws Exception {
        MvcResult result = mvc.perform(token(app.proof(TOKEN_ENDPOINT, nonce), form)).andReturn();
        Map<String, Object> body = JSONObjectUtils.parse(result.getResponse().getContentAsString());
        return new Exchange(result.getResponse().getStatus(), (String) body.get("access_token"),
                (String) body.get("refresh_token"), (String) body.get("error"),
                result.getResponse().getHeader("DPoP-Nonce"), Boolean.TRUE.equals(body.get("alex_wipe")),
                (String) body.get("alex_reason"));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder token(String proof,
            Map<String, String> form) {
        var request = post("/oauth/token").contentType(MediaType.APPLICATION_FORM_URLENCODED).header("DPoP", proof);
        form.forEach(request::param);
        return request;
    }

    private static Map<String, String> codeForm(DesktopApp app, String code, String resource) {
        return new java.util.LinkedHashMap<>(Map.of("grant_type", "authorization_code", "code", code,
                "redirect_uri", "http://127.0.0.1:53682/callback", "code_verifier", app.verifier,
                "client_id", "alex-desktop", "resource", resource));
    }

    private String approve(Cookie session, DesktopApp app, String deviceName, String... resources) throws Exception {
        ResultActions approved = mvc.perform(postJson("/oauth/authorize", decision(app, true, deviceName, resources))
                .cookie(session)).andExpect(status().isOk());
        Map<String, String> query = callback(approved.andReturn().getResponse().getContentAsString());
        assertThat(query).containsEntry("state", app.state).containsEntry("iss", "https://api.test");
        return query.get("code");
    }

    private static Map<String, String> callback(String json) throws Exception {
        URI uri = URI.create((String) JSONObjectUtils.parse(json).get("redirectTo"));
        assertThat(uri.getScheme() + "://" + uri.getAuthority() + uri.getPath())
                .isEqualTo("http://127.0.0.1:53682/callback");
        return UriComponentsBuilder.fromUri(uri).build(true).getQueryParams().toSingleValueMap().entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey,
                        e -> java.net.URLDecoder.decode(e.getValue(), java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static String request(DesktopApp app, String... resources) throws Exception {
        return requestFields(app, resources) + "}";
    }

    private static String decision(DesktopApp app, boolean approve, String deviceName, String... resources)
            throws Exception {
        return requestFields(app, resources) + ",\"approve\":" + approve
                + (deviceName == null ? "" : ",\"deviceName\":\"" + deviceName + "\"") + "}";
    }

    private static String requestFields(DesktopApp app, String... resources) throws Exception {
        return """
                {"response_type":"code","client_id":"alex-desktop","redirect_uri":"http://127.0.0.1:53682/callback",
                 "code_challenge":"%s","code_challenge_method":"S256","state":"%s","dpop_jkt":"%s","resource":[%s]"""
                .formatted(app.challenge(), app.state, app.jkt(),
                        String.join(",", java.util.Arrays.stream(resources).map(r -> "\"" + r + "\"").toList()));
    }
}
