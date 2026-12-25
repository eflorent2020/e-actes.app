package fr.alex_app.api.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.SignedJWT;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.common.Tokens;
import jakarta.servlet.http.Cookie;

/**
 * An MCP assistant (Claude Code, run by Claudian) as an OAuth client of mcp (`eactes-assistant`): consent on the site with its localhost callback, code + PKCE
 * without DPoP, bearer tokens for mcp only, refresh rotation. The desktop app keeps its DPoP rules.
 */
class AssistantAuthorizationTests extends IntegrationTest {

    static final String CALLBACK = "http://localhost:41234/callback";
    static final String MCP = "https://mcp.alex-app.fr";
    static final String MCP_ENDPOINT = "https://mcp.alex-app.fr/mcp";
    static final String OCR = "https://ocr.alex-app.fr";

    final String verifier = Tokens.newToken() + "-pkce";
    final String state = Tokens.newToken();

    @Test
    void consentCodeBearerTokenAndRefreshRotation() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "FREEBIE");

        // no resource, no dpop_jkt, a localhost callback: what Claude Code sends
        mvc.perform(postJson("/oauth/authorize/check", request(null, null)).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientName").value("Assistant IA (Claudian, Claude Code…)"))
                .andExpect(jsonPath("$.resources[0]").value(MCP))
                .andExpect(jsonPath("$.scopes[0]").value("mcp:tools"))
                .andExpect(jsonPath("$.alreadyConnected").value(false));
        String code = approve(session, request(null, null), "Cabinet — PC");

        MvcResult issued = mvc.perform(token(codeForm(code, null))).andExpect(status().isOk())
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(jsonPath("$.scope").value("mcp:tools"))
                .andReturn();
        Map<String, Object> body = JSONObjectUtils.parse(issued.getResponse().getContentAsString());
        var claims = SignedJWT.parse((String) body.get("access_token")).getJWTClaimsSet();
        assertThat(claims.getAudience()).containsExactly(MCP);
        assertThat(claims.getStringClaim("client_id")).isEqualTo("eactes-assistant");
        assertThat(claims.getClaim("cnf")).as("not bound to a key").isNull();
        assertThat(jdbc.queryForObject("SELECT device_name FROM oauth_grant WHERE client_id = 'eactes-assistant' "
                + "AND dpop_jkt IS NULL ORDER BY created_at DESC LIMIT 1", String.class)).isEqualTo("Cabinet — PC");

        // refresh without a proof and without resource (the grant's own), then a replay revokes the grant
        String firstRefresh = (String) body.get("refresh_token");
        MvcResult refreshed = mvc.perform(token(refreshForm(firstRefresh, null))).andExpect(status().isOk())
                .andExpect(jsonPath("$.token_type").value("Bearer")).andReturn();
        String secondRefresh = (String) JSONObjectUtils.parse(refreshed.getResponse().getContentAsString())
                .get("refresh_token");
        assertThat(secondRefresh).isNotEqualTo(firstRefresh);
        mvc.perform(token(refreshForm(firstRefresh, MCP))).andExpect(jsonPath("$.error").value("invalid_grant"));
        mvc.perform(token(refreshForm(secondRefresh, MCP))).andExpect(jsonPath("$.error").value("invalid_grant"));
    }

    @Test
    void theMcpEndpointNamesTheMcpResource() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "CUSTOMER");
        mvc.perform(postJson("/oauth/authorize/check", request(MCP_ENDPOINT, "mcp:tools")).cookie(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resources[0]").value(MCP));
        String code = approve(session, request(MCP_ENDPOINT, "mcp:tools"), null);
        mvc.perform(token(codeForm(code, MCP_ENDPOINT))).andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("mcp:tools"));
    }

    @Test
    void claudeCodeNeverGetsOcrAndTheDesktopAppKeepsItsRules() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "CUSTOMER");
        mvc.perform(postJson("/oauth/authorize/check", request(OCR, null)).cookie(session))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AUTHORIZATION_REQUEST"));

        // the desktop app: still a key and 127.0.0.1, never localhost, never bearer
        String desktopLocalhost = request(OCR, null).replace("\"eactes-assistant\"", "\"eactes-desktop\"");
        mvc.perform(postJson("/oauth/authorize/check", desktopLocalhost).cookie(session))
                .andExpect(status().isBadRequest());
        String desktopNoKey = desktopLocalhost.replace(CALLBACK, "http://127.0.0.1:41234/callback");
        mvc.perform(postJson("/oauth/authorize/check", desktopNoKey).cookie(session))
                .andExpect(status().isBadRequest());
        Map<String, String> desktopForm = new LinkedHashMap<>(Map.of("grant_type", "refresh_token",
                "refresh_token", "x".repeat(43), "client_id", "eactes-desktop", "resource", OCR));
        mvc.perform(token(desktopForm)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_dpop_proof"));

        // a plain account has no mcp access
        Cookie plain = registeredUser(uniqueEmail());
        mvc.perform(postJson("/oauth/authorize/check", request(null, null)).cookie(plain))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_ALLOWED"));
    }

    @Test
    void theCodeNeedsTheVerifierAndTheSameCallback() throws Exception {
        Cookie session = registeredUser(uniqueEmail(), "USER", "FREEBIE");
        Map<String, String> wrongCallback = codeForm(approve(session, request(null, null), null), null);
        wrongCallback.put("redirect_uri", "http://localhost:9/callback");
        mvc.perform(token(wrongCallback)).andExpect(jsonPath("$.error").value("invalid_grant"));
        Map<String, String> wrongVerifier = codeForm(approve(session, request(null, null), null), null);
        wrongVerifier.put("code_verifier", "y".repeat(43));
        mvc.perform(token(wrongVerifier)).andExpect(jsonPath("$.error").value("invalid_grant"));
    }

    // ------------------------------------------------------------------ helpers

    private String request(String resource, String scope) {
        return """
                {"response_type":"code","client_id":"eactes-assistant","redirect_uri":"%s",
                 "code_challenge":"%s","code_challenge_method":"S256","state":"%s"%s%s}"""
                .formatted(CALLBACK, Tokens.s256(verifier), state,
                        resource == null ? "" : ",\"resource\":[\"" + resource + "\"]",
                        scope == null ? "" : ",\"scope\":\"" + scope + "\"");
    }

    private String approve(Cookie session, String request, String deviceName) throws Exception {
        String body = request.substring(0, request.length() - 1) + ",\"approve\":true"
                + (deviceName == null ? "" : ",\"deviceName\":\"" + deviceName + "\"") + "}";
        String json = mvc.perform(postJson("/oauth/authorize", body).cookie(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        URI uri = URI.create((String) JSONObjectUtils.parse(json).get("redirectTo"));
        assertThat(uri.getScheme() + "://" + uri.getAuthority() + uri.getPath()).isEqualTo(CALLBACK);
        Map<String, String> query = UriComponentsBuilder.fromUri(uri).build(true).getQueryParams().toSingleValueMap();
        assertThat(query).containsEntry("state", state);
        return query.get("code");
    }

    private Map<String, String> codeForm(String code, String resource) {
        Map<String, String> form = new LinkedHashMap<>(Map.of("grant_type", "authorization_code", "code", code,
                "redirect_uri", CALLBACK, "code_verifier", verifier, "client_id", "eactes-assistant"));
        if (resource != null) {
            form.put("resource", resource);
        }
        return form;
    }

    private static Map<String, String> refreshForm(String refreshToken, String resource) {
        Map<String, String> form = new LinkedHashMap<>(Map.of("grant_type", "refresh_token",
                "refresh_token", refreshToken, "client_id", "eactes-assistant"));
        if (resource != null) {
            form.put("resource", resource);
        }
        return form;
    }

    /** A token request as Claude Code sends it: a form, no DPoP header. */
    private static MockHttpServletRequestBuilder token(Map<String, String> form) {
        var request = post("/oauth/token").contentType(MediaType.APPLICATION_FORM_URLENCODED);
        form.forEach(request::param);
        return request;
    }
}
