package fr.alex_app.api.billing.einvoicing;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.billing.BillingProperties;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;

/**
 * The e-invoicing platform's configuration (§F13): one active at most, mode TEST or LIVE, credentials write-only
 * (AES-256-GCM under ALEX_BILLING_MASTER_KEY, the row's id as associated data), never read back by the API.
 */
@Service
public class EInvoicingService {

    public record Platform(UUID id, String code, String displayName, String apiBaseUrl, String mode,
            boolean credentialsSet, boolean active, Instant lastTestAt, String lastTestResult, Instant createdAt,
            Instant updatedAt) {
    }

    public record PlatformRequest(String code, String displayName, String apiBaseUrl, String mode) {
    }

    public record CredentialsRequest(String credentials) {
    }

    private static final int IV = 12;

    private final JdbcClient jdbc;
    private final AdminEvents events;
    private final Clock clock;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public EInvoicingService(JdbcClient jdbc, AdminEvents events, BillingProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
        String raw = properties.masterKey();
        if (raw == null || raw.isBlank()) {
            this.key = null;
        } else {
            byte[] bytes = Base64.getDecoder().decode(raw.strip());
            if (bytes.length != 32) {
                throw new IllegalStateException("alex.billing.master-key must be 32 bytes (base64)");
            }
            this.key = new SecretKeySpec(bytes, "AES");
        }
    }

    public List<Platform> list() {
        return jdbc.sql("SELECT * FROM einvoicing_platform ORDER BY created_at").query(this::map).list();
    }

    @Transactional
    public Platform create(UUID admin, PlatformRequest r) {
        check(r, true);
        Instant now = clock.instant();
        UUID id = jdbc.sql("""
                INSERT INTO einvoicing_platform (code, display_name, api_base_url, mode, created_at, updated_at)
                VALUES (:code, :name, :url, :mode, :now, :now) RETURNING id""")
                .param("code", r.code().strip()).param("name", r.displayName().strip()).param("url", r.apiBaseUrl().strip())
                .param("mode", r.mode()).param("now", ts(now)).query(UUID.class).single();
        events.record(admin, "einvoicing:" + id, "EINVOICING_PLATFORM_CREATED", Map.of("code", r.code()), now);
        return get(id);
    }

    @Transactional
    public Platform update(UUID admin, UUID id, PlatformRequest r) {
        Platform p = get(id);
        check(r, false);
        Instant now = clock.instant();
        jdbc.sql("""
                UPDATE einvoicing_platform SET display_name = COALESCE(:name, display_name),
                    api_base_url = COALESCE(:url, api_base_url), mode = COALESCE(:mode, mode), updated_at = :now
                WHERE id = :id""")
                .param("id", id).param("name", r.displayName()).param("url", r.apiBaseUrl()).param("mode", r.mode())
                .param("now", ts(now)).update();
        events.record(admin, "einvoicing:" + id, "EINVOICING_PLATFORM_UPDATED", Map.of("code", p.code()), now);
        return get(id);
    }

    @Transactional
    public Platform credentials(UUID admin, UUID id, CredentialsRequest r) {
        get(id);
        if (r == null || r.credentials() == null || r.credentials().isBlank() || r.credentials().length() > 8192) {
            throw ApiException.validation("credentials", "REQUIRED", "The platform's credentials (at most 8 KB).");
        }
        if (key == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BILLING_NOT_CONFIGURED",
                    "No master key for the billing secrets (ALEX_BILLING_MASTER_KEY).");
        }
        Instant now = clock.instant();
        jdbc.sql("""
                UPDATE einvoicing_platform SET credentials_ciphertext = :c, credentials_kid = '1', updated_at = :now
                WHERE id = :id""").param("id", id).param("c", seal(r.credentials(), id)).param("now", ts(now)).update();
        events.record(admin, "einvoicing:" + id, "EINVOICING_CREDENTIALS_SET", Map.of(), now);
        return get(id);
    }

    /** Lot 5 checks what can be checked without transmitting: URL, credentials present and decrypting. */
    @Transactional
    public Platform test(UUID admin, UUID id) {
        Platform p = get(id);
        String result;
        if (!p.credentialsSet()) {
            result = "NO_CREDENTIALS";
        } else {
            byte[] stored = jdbc.sql("SELECT credentials_ciphertext FROM einvoicing_platform WHERE id = :id")
                    .param("id", id).query((rs, n) -> rs.getBytes(1)).single();
            try {
                open(stored, id);
                result = "CONFIGURED (transmission: lot 9)";
            } catch (RuntimeException e) {
                result = "CREDENTIALS_UNREADABLE";
            }
        }
        Instant now = clock.instant();
        jdbc.sql("UPDATE einvoicing_platform SET last_test_at = :now, last_test_result = :r WHERE id = :id")
                .param("id", id).param("r", result).param("now", ts(now)).update();
        events.record(admin, "einvoicing:" + id, "EINVOICING_TESTED", Map.of("result", result), now);
        return get(id);
    }

    @Transactional
    public Platform activate(UUID admin, UUID id) {
        Platform p = get(id);
        if (!p.credentialsSet()) {
            throw new ApiException(HttpStatus.CONFLICT, "NO_CREDENTIALS", "Set the platform's credentials first.");
        }
        Instant now = clock.instant();
        jdbc.sql("UPDATE einvoicing_platform SET active = false, updated_at = :now WHERE active AND id <> :id")
                .param("id", id).param("now", ts(now)).update();
        jdbc.sql("UPDATE einvoicing_platform SET active = true, updated_at = :now WHERE id = :id")
                .param("id", id).param("now", ts(now)).update();
        events.record(admin, "einvoicing:" + id, "EINVOICING_ACTIVATED", Map.of("code", p.code(), "mode", p.mode()), now);
        return get(id);
    }

    public Platform get(UUID id) {
        return jdbc.sql("SELECT * FROM einvoicing_platform WHERE id = :id").param("id", id).query(this::map).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such platform."));
    }

    private static void check(PlatformRequest r, boolean creating) {
        if (r == null) {
            throw ApiException.validation("code", "REQUIRED", "A body.");
        }
        if (creating && (r.code() == null || !r.code().strip().matches("[a-z0-9-]{2,40}"))) {
            throw ApiException.validation("code", "INVALID", "2 to 40 of a-z, 0-9, -.");
        }
        if (creating && (r.displayName() == null || r.displayName().isBlank())) {
            throw ApiException.validation("displayName", "REQUIRED", "A name.");
        }
        if ((creating || r.apiBaseUrl() != null) && (r.apiBaseUrl() == null || !r.apiBaseUrl().strip().startsWith("https://"))) {
            throw ApiException.validation("apiBaseUrl", "INVALID", "An https:// URL.");
        }
        if ((creating || r.mode() != null) && !"TEST".equals(r.mode()) && !"LIVE".equals(r.mode())) {
            throw ApiException.validation("mode", "INVALID", "TEST or LIVE.");
        }
    }

    private byte[] seal(String secret, UUID id) {
        byte[] iv = new byte[IV];
        random.nextBytes(iv);
        byte[] sealed = run(Cipher.ENCRYPT_MODE, iv, id, secret.getBytes(StandardCharsets.UTF_8));
        return ByteBuffer.allocate(IV + sealed.length).put(iv).put(sealed).array();
    }

    private String open(byte[] stored, UUID id) {
        byte[] plain = run(Cipher.DECRYPT_MODE, Arrays.copyOfRange(stored, 0, IV), id,
                Arrays.copyOfRange(stored, IV, stored.length));
        return new String(plain, StandardCharsets.UTF_8);
    }

    private byte[] run(int mode, byte[] iv, UUID aad, byte[] input) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, key, new GCMParameterSpec(128, iv));
            c.updateAAD(aad.toString().getBytes(StandardCharsets.US_ASCII));
            return c.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("credentials do not decrypt", e);
        }
    }

    private Platform map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Platform(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("display_name"),
                rs.getString("api_base_url"), rs.getString("mode"), rs.getBytes("credentials_ciphertext") != null,
                rs.getBoolean("active"), instant(rs, "last_test_at"), rs.getString("last_test_result"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }
}
