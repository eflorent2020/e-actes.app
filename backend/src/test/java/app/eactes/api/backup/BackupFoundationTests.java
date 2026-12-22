package app.eactes.api.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import app.eactes.api.IntegrationTest;
import app.eactes.api.backup.crypto.Enc;
import app.eactes.api.oauth.AccessTokenIssuer;
import app.eactes.api.oauth.GrantRepository;
import jakarta.servlet.http.Cookie;

/**
 * Phase 2 of the backup (plugin's BACKUP-PLAN.md): the API as resource server of /backup/v1, the mirror and its
 * keyring, isolation between accounts (routes and Row Level Security), immediate revocation, plugin version.
 * Access tokens are minted by the API's own issuer for a real grant (the OAuth flow itself is
 * DesktopAuthorizationTests').
 */
class BackupFoundationTests extends IntegrationTest {

    static final String BACKUP = "https://api.e-actes.app/backup";
    static final String CLIENT = "obsidian-plugin/0.2.0; formats=1-1";
    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired
    AccessTokenIssuer issuer;

    @Autowired
    GrantRepository grants;

    @Autowired
    TransactionTemplate tx;

    /** One desktop app of one account: its DPoP key, its grant, its backup key pair (public half only here). */
    final class Device {
        final UUID userId;
        final List<String> roles;
        final ECKey dpop = new ECKeyGenerator(Curve.P_256).generate();
        final UUID grantId;
        final byte[] devicePub = randomPublicKey();

        Device(UUID userId, String... roles) throws Exception {
            this.userId = userId;
            this.roles = List.of(roles);
            this.grantId = grants.create(userId, "eactes-desktop", "Poste " + UUID.randomUUID().toString().substring(0, 4),
                    dpop.computeThumbprint().toString(), List.of(BACKUP), List.of("backup:rw"),
                    Instant.now().plusSeconds(86_400), Instant.now());
        }

        String token(String audience) throws Exception {
            return issuer.issue(userId, roles, audience, "backup:rw", grantId, "eactes-desktop",
                    dpop.computeThumbprint().toString());
        }

        MockHttpServletRequestBuilder call(HttpMethod method, String path) throws Exception {
            return signed(method, path, token(BACKUP), "http://localhost" + path.replaceAll("\\?.*", ""));
        }

        MockHttpServletRequestBuilder signed(HttpMethod method, String path, String token, String htu) throws Exception {
            return unversioned(method, path, token, htu).header("X-Eactes-Client", CLIENT);
        }

        MockHttpServletRequestBuilder unversioned(HttpMethod method, String path, String token, String htu) throws Exception {
            return request(method, path).header("Authorization", "DPoP " + token).header("DPoP", proof(method.name(), htu, token));
        }

        String proof(String htm, String htu, String token) throws Exception {
            JWTClaimsSet claims = new JWTClaimsSet.Builder().jwtID(UUID.randomUUID().toString()).claim("htm", htm)
                    .claim("htu", htu).claim("ath", BackupTokenHash.of(token)).issueTime(new Date()).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt"))
                    .jwk(dpop.toPublicJWK()).build(), claims);
            jwt.sign(new ECDSASigner(dpop));
            return jwt.serialize();
        }
    }

    /** The proof's ath: base64url SHA-256 of the access token. */
    static final class BackupTokenHash {
        static String of(String token) throws Exception {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(MessageDigest.getInstance("SHA-256").digest(token.getBytes()));
        }
    }

    // ---------------------------------------------------------------- helpers

    private UUID account(String... roles) throws Exception {
        String email = uniqueEmail();
        registeredUser(email, roles);
        return jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
    }

    private static byte[] randomPublicKey() {
        try {
            ECKey k = new ECKeyGenerator(Curve.P_256).generate();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(4);
            out.writeBytes(k.getX().decode());
            out.writeBytes(k.getY().decode());
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    static String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static byte[] sha256(byte[] b) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(b);
    }

    /** enc("keyring", vaultId, uint64(e), SHA-256(RecPub), uint64(n), (deviceId, SHA-256(DevPub)) sorted). */
    static byte[] keyringHeader(UUID vaultId, long epoch, byte[] recPub, List<Device> devices) throws Exception {
        List<Device> sorted = new ArrayList<>(devices);
        sorted.sort(Comparator.comparing(d -> BackupDtos.uuidBytes(d.grantId), java.util.Arrays::compareUnsigned));
        List<byte[]> f = new ArrayList<>(List.of(BackupDtos.uuidBytes(vaultId), Enc.u64(epoch), sha256(recPub), Enc.u64(sorted.size())));
        for (Device d : sorted) {
            f.add(BackupDtos.uuidBytes(d.grantId));
            f.add(sha256(d.devicePub));
        }
        return Enc.enc("keyring", f.toArray(byte[][]::new));
    }

    record Created(UUID vaultId, byte[] recPub) {
    }

    private Created createVault(Device d) throws Exception {
        UUID vaultId = UUID.randomUUID();
        byte[] recPub = randomPublicKey();
        mvc.perform(d.call(HttpMethod.PUT, "/backup/v1/vault").contentType(MediaType.APPLICATION_JSON)
                .content(createBody(vaultId, recPub, keyringHeader(vaultId, 0, recPub, List.of(d)), d)))
                .andExpect(status().isOk());
        return new Created(vaultId, recPub);
    }

    private static String createBody(UUID vaultId, byte[] recPub, byte[] header, Device d) {
        return """
                {"vaultId":"%s","recoveryPub":"%s","labelCiphertext":"%s",
                 "keyring":{"header":"%s","tag":"%s","envRec":"%s"},
                 "device":{"devicePub":"%s","envDev":"%s"}}""".formatted(vaultId, b64(recPub), b64(random(40)),
                b64(header), b64(random(32)), b64(random(141)), b64(d.devicePub), b64(random(141)));
    }

    private static String deviceBody(byte[] header, Device d) {
        return """
                {"header":"%s","tag":"%s","devicePub":"%s","envDev":"%s"}""".formatted(b64(header), b64(random(32)),
                b64(d.devicePub), b64(random(141)));
    }

    // ---------------------------------------------------------------- tests

    @Test
    void aBetaAccountCreatesItsMirrorAndReadsItsKeyringAndUsage() throws Exception {
        UUID user = account("USER", "BACKUP_BETA");
        jdbc.update("UPDATE app_user SET backup_quota_bytes = ? WHERE id = ?", 10L << 30, user);
        Device a = new Device(user, "USER", "BACKUP_BETA");

        mvc.perform(a.call(HttpMethod.GET, "/backup/v1/vault")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NO_VAULT"));
        mvc.perform(a.call(HttpMethod.GET, "/backup/v1/head")).andExpect(status().isNotFound());
        Created v = createVault(a);
        mvc.perform(a.call(HttpMethod.GET, "/backup/v1/head")).andExpect(status().isOk())
                .andExpect(jsonPath("$.headN").value(0)).andExpect(jsonPath("$.headToken").doesNotExist())
                .andExpect(jsonPath("$.seq").value(0)).andExpect(jsonPath("$.epoch").value(0))
                .andExpect(jsonPath("$.rotationRequired").value(false)).andExpect(jsonPath("$.formatVersion").value(1))
                .andExpect(jsonPath("$.usage").doesNotExist());

        mvc.perform(a.call(HttpMethod.GET, "/backup/v1/vault")).andExpect(status().isOk())
                .andExpect(jsonPath("$.vaultId").value(v.vaultId().toString()))
                .andExpect(jsonPath("$.epoch").value(0)).andExpect(jsonPath("$.headN").value(0))
                .andExpect(jsonPath("$.recoveryPub").value(b64(v.recPub())))
                .andExpect(jsonPath("$.formatVersion").value(1)).andExpect(jsonPath("$.allowedFormat").value(1))
                .andExpect(jsonPath("$.usage.quotaBytes").value(10L << 30))
                .andExpect(jsonPath("$.client.minClientVersion").value("0.0.0"));
        mvc.perform(a.call(HttpMethod.GET, "/backup/v1/keyring")).andExpect(status().isOk())
                .andExpect(jsonPath("$.epoch").value(0))
                .andExpect(jsonPath("$.devices[0].grantId").value(a.grantId.toString()))
                .andExpect(jsonPath("$.devices[0].devicePub").value(b64(a.devicePub)))
                .andExpect(jsonPath("$.envDev").isNotEmpty());
        mvc.perform(a.call(HttpMethod.GET, "/backup/v1/keyring?epoch=1")).andExpect(status().isNotFound());
        mvc.perform(a.call(HttpMethod.GET, "/backup/v1/usage")).andExpect(status().isOk())
                .andExpect(jsonPath("$.storedBytes").value(0));
        // a second mirror is refused: replacing needs a confirmation on the site
        mvc.perform(a.call(HttpMethod.PUT, "/backup/v1/vault").contentType(MediaType.APPLICATION_JSON)
                .content(createBody(UUID.randomUUID(), v.recPub(), keyringHeader(v.vaultId(), 0, v.recPub(), List.of(a)), a)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VAULT_EXISTS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM backup_event", Integer.class))
                .as("RLS: without an account bound, nothing is visible").isZero();
    }

    @Test
    void aHeaderThatDoesNotDescribeTheMirrorIsRefused() throws Exception {
        Device a = new Device(account("USER", "BACKUP_BETA"), "USER", "BACKUP_BETA");
        UUID vaultId = UUID.randomUUID();
        byte[] recPub = randomPublicKey();
        for (byte[] header : List.of(keyringHeader(vaultId, 0, randomPublicKey(), List.of(a)), keyringHeader(UUID.randomUUID(), 0, recPub, List.of(a)),
                keyringHeader(vaultId, 1, recPub, List.of(a)), keyringHeader(vaultId, 0, recPub, List.of()), "garbage".getBytes())) {
            mvc.perform(a.call(HttpMethod.PUT, "/backup/v1/vault").contentType(MediaType.APPLICATION_JSON)
                    .content(createBody(vaultId, recPub, header, a)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("KEYRING_MISMATCH"));
        }
        mvc.perform(a.call(HttpMethod.PUT, "/backup/v1/vault").contentType(MediaType.APPLICATION_JSON)
                .content(createBody(vaultId, recPub, keyringHeader(vaultId, 0, recPub, List.of(a)), a).replace("\"recoveryPub\":\"", "\"recoveryPub\":\"!")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void devicesJoinTheKeyringByPairingOrRecoveryOnly() throws Exception {
        UUID user = account("USER", "BACKUP_BETA");
        Device a = new Device(user, "USER", "BACKUP_BETA");
        Device b = new Device(user, "USER", "BACKUP_BETA");
        Device c = new Device(user, "USER", "BACKUP_BETA");
        Created v = createVault(a);

        // b, alone (recovery phrase path), adds its own key; the header must list a and b
        mvc.perform(b.call(HttpMethod.PUT, "/backup/v1/keyring/0/devices/" + b.grantId).contentType(MediaType.APPLICATION_JSON)
                .content(deviceBody(keyringHeader(v.vaultId(), 0, v.recPub(), List.of(b)), b)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("KEYRING_MISMATCH"));
        mvc.perform(b.call(HttpMethod.PUT, "/backup/v1/keyring/0/devices/" + b.grantId).contentType(MediaType.APPLICATION_JSON)
                .content(deviceBody(keyringHeader(v.vaultId(), 0, v.recPub(), List.of(a, b)), b)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.devices.length()").value(2));
        // c holds no key yet: it cannot add another device; a (key holder, after pairing) can add c
        Device d = new Device(user, "USER", "BACKUP_BETA");
        mvc.perform(c.call(HttpMethod.PUT, "/backup/v1/keyring/0/devices/" + d.grantId).contentType(MediaType.APPLICATION_JSON)
                .content(deviceBody(keyringHeader(v.vaultId(), 0, v.recPub(), List.of(a, b, d)), d)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_KEY_HOLDER"));
        mvc.perform(a.call(HttpMethod.PUT, "/backup/v1/keyring/0/devices/" + c.grantId).contentType(MediaType.APPLICATION_JSON)
                .content(deviceBody(keyringHeader(v.vaultId(), 0, v.recPub(), List.of(a, b, c)), c)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.devices.length()").value(3))
                .andExpect(jsonPath("$.envDev").isNotEmpty());
        mvc.perform(a.call(HttpMethod.PUT, "/backup/v1/keyring/1/devices/" + c.grantId).contentType(MediaType.APPLICATION_JSON)
                .content(deviceBody(keyringHeader(v.vaultId(), 1, v.recPub(), List.of(a, b, c)), c)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EPOCH_CHANGED"));
        // a grant of another account is not a device of this one
        Device stranger = new Device(account("USER", "BACKUP_BETA"), "USER", "BACKUP_BETA");
        mvc.perform(a.call(HttpMethod.PUT, "/backup/v1/keyring/0/devices/" + stranger.grantId).contentType(MediaType.APPLICATION_JSON)
                .content(deviceBody(keyringHeader(v.vaultId(), 0, v.recPub(), List.of(a, b, c, stranger)), stranger)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("UNKNOWN_DEVICE"));
    }

    @Test
    void anotherAccountSeesNothingOnAnyRouteNorInTheDatabase() throws Exception {
        UUID owner = account("USER", "BACKUP_BETA");
        Device a = new Device(owner, "USER", "BACKUP_BETA");
        Created v = createVault(a);
        UUID otherUser = account("USER", "BACKUP_BETA");
        Device other = new Device(otherUser, "USER", "BACKUP_BETA");

        mvc.perform(other.call(HttpMethod.GET, "/backup/v1/vault")).andExpect(status().isNotFound());
        mvc.perform(other.call(HttpMethod.GET, "/backup/v1/head")).andExpect(status().isNotFound());
        mvc.perform(other.call(HttpMethod.GET, "/backup/v1/keyring")).andExpect(status().isNotFound());
        mvc.perform(other.call(HttpMethod.GET, "/backup/v1/usage")).andExpect(status().isOk())
                .andExpect(jsonPath("$.storedBytes").value(0));
        mvc.perform(other.call(HttpMethod.PUT, "/backup/v1/keyring/0/devices/" + a.grantId).contentType(MediaType.APPLICATION_JSON)
                .content(deviceBody(keyringHeader(v.vaultId(), 0, v.recPub(), List.of(a)), a)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NO_VAULT"));

        // Row Level Security, live: no account bound = no row; the other account bound = no row; the owner = its row
        assertThat(jdbc.queryForObject("SELECT count(*) FROM backup_vault", Integer.class)).isZero();
        assertThat(visibleVaults(otherUser)).isZero();
        assertThat(visibleVaults(owner)).isOne();
        // and writing a row for another account is refused by the policy
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, otherUser.toString());
            jdbc.update("INSERT INTO backup_usage (user_id) VALUES (?) ON CONFLICT DO NOTHING", owner);
        })).hasMessageContaining("row-level security");
    }

    private int visibleVaults(UUID bound) {
        return tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, bound.toString());
            return jdbc.queryForObject("SELECT count(*) FROM backup_vault", Integer.class);
        });
    }

    @Test
    void tokenProofDeviceAndVersionAreCheckedOnEveryRequest() throws Exception {
        UUID user = account("USER", "BACKUP_BETA");
        Device a = new Device(user, "USER", "BACKUP_BETA");
        String url = "http://localhost/backup/v1/usage";

        mvc.perform(get("/backup/v1/usage")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "DPoP error=\"invalid_token\", algs=\"ES256\""));
        mvc.perform(get("/backup/v1/usage").header("Authorization", "Bearer " + a.token(BACKUP)).header("X-Eactes-Client", CLIENT))
                .andExpect(status().isUnauthorized());
        // a token for another service, a proof for another URL, a replayed proof
        mvc.perform(a.signed(HttpMethod.GET, "/backup/v1/usage", a.token("https://ocr.e-actes.app"), url))
                .andExpect(status().isUnauthorized());
        mvc.perform(a.signed(HttpMethod.GET, "/backup/v1/usage", a.token(BACKUP), "http://localhost/backup/v1/vault"))
                .andExpect(status().isUnauthorized());
        String token = a.token(BACKUP);
        String proof = a.proof("GET", url, token);
        mvc.perform(get("/backup/v1/usage").header("Authorization", "DPoP " + token).header("DPoP", proof)
                .header("X-Eactes-Client", CLIENT)).andExpect(status().isOk());
        mvc.perform(get("/backup/v1/usage").header("Authorization", "DPoP " + token).header("DPoP", proof)
                .header("X-Eactes-Client", CLIENT)).andExpect(status().isUnauthorized());
        // a key other than the token's
        Device thief = new Device(user, "USER", "BACKUP_BETA");
        mvc.perform(get("/backup/v1/usage").header("Authorization", "DPoP " + token)
                .header("DPoP", thief.proof("GET", url, token)).header("X-Eactes-Client", CLIENT))
                .andExpect(status().isUnauthorized());

        // roles: a token without BACKUP_BETA is a 403
        Device customer = new Device(account("USER", "CUSTOMER"), "USER", "CUSTOMER");
        mvc.perform(customer.call(HttpMethod.GET, "/backup/v1/usage")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // plugin version: missing or malformed is refused, reads included
        mvc.perform(a.unversioned(HttpMethod.GET, "/backup/v1/usage", a.token(BACKUP), url))
                .andExpect(status().isUpgradeRequired()).andExpect(jsonPath("$.code").value("CLIENT_TOO_OLD"))
                .andExpect(jsonPath("$.minClientVersion").value("0.0.0"));
        mvc.perform(a.unversioned(HttpMethod.GET, "/backup/v1/usage", a.token(BACKUP), url).header("X-Eactes-Client", "curl/8"))
                .andExpect(status().isUpgradeRequired());

        // revocation applies to the very next request, the 5-minute token is still valid
        String stillValid = a.token(BACKUP);
        grants.revoke(a.grantId, "USER", Instant.now());
        mvc.perform(a.signed(HttpMethod.GET, "/backup/v1/usage", stillValid, url)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEVICE_REVOKED"));
    }

    @Test
    void deletingTheAccountErasesTheBackupRowsAndQueuesTheS3Prefix() throws Exception {
        String email = uniqueEmail();
        Cookie session = registeredUser(email, "USER", "BACKUP_BETA");
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        createVault(new Device(user, "USER", "BACKUP_BETA"));
        String prefix = tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            return jdbc.queryForObject("SELECT storage_prefix FROM backup_vault", String.class);
        });

        mvc.perform(postJson("/account/deletion", "{\"password\":\"" + PASSWORD + "\"}").cookie(session))
                .andExpect(status().isAccepted());
        mvc.perform(postJson("/account/deletion/confirm", "{\"token\":\"" + emailedToken(email, "CONFIRM_DELETION") + "\"}"))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM backup_purge WHERE storage_prefix = ?", Integer.class, prefix)).isOne();
        assertThat(visibleVaults(user)).isZero();
        Integer left = tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            return jdbc.queryForObject("SELECT count(*) FROM backup_keyring", Integer.class)
                    + jdbc.queryForObject("SELECT count(*) FROM backup_device_key", Integer.class)
                    + jdbc.queryForObject("SELECT count(*) FROM backup_event", Integer.class);
        });
        assertThat(left).isZero();
    }

    @Test
    void anAdminSetsTheBackupQuota() throws Exception {
        Cookie admin = registeredUser(uniqueEmail(), "USER", "ADMIN");
        UUID user = account("USER", "BACKUP_BETA");
        mvc.perform(put("/admin/users/" + user + "/backup-quota").contentType(MediaType.APPLICATION_JSON)
                .content("{\"quotaBytes\":5368709120}").with(csrf()).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.quotaBytes").value(5368709120L));
        assertThat(jdbc.queryForObject("SELECT backup_quota_bytes FROM app_user WHERE id = ?", Long.class, user))
                .isEqualTo(5368709120L);
        mvc.perform(put("/admin/users/" + user + "/backup-quota").contentType(MediaType.APPLICATION_JSON)
                .content("{\"quotaBytes\":-1}").with(csrf()).cookie(admin)).andExpect(status().isBadRequest());
        Cookie notAdmin = registeredUser(uniqueEmail());
        mvc.perform(put("/admin/users/" + user + "/backup-quota").contentType(MediaType.APPLICATION_JSON)
                .content("{\"quotaBytes\":1}").with(csrf()).cookie(notAdmin)).andExpect(status().isForbidden());
    }
}
