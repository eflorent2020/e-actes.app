package fr.alex_app.api.oauth;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.textArray;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import fr.alex_app.api.common.Tokens;

/** eactes.oauth_authorization_code: what the user approved, for 60 seconds, behind a single-use code. */
@Repository
public class AuthorizationCodeRepository {

    public record Code(byte[] hash, UUID userId, String clientId, String redirectUri, String codeChallenge,
            String dpopJkt, List<String> resources, List<String> scopes, String deviceName, Instant expiresAt,
            Instant consumedAt, UUID grantId) {
    }

    private final JdbcClient jdbc;

    public AuthorizationCodeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public String create(UUID userId, AuthorizationRequest request, List<String> scopes, String deviceName,
            Instant expiresAt, Instant now) {
        String code = Tokens.newToken();
        jdbc.sql("""
                INSERT INTO oauth_authorization_code (code_hash, user_id, client_id, redirect_uri, code_challenge,
                    dpop_jkt, resources, scopes, device_name, expires_at, created_at)
                VALUES (:hash, :user, :client, :redirect, :challenge, :jkt, CAST(:resources AS text[]),
                    CAST(:scopes AS text[]), :name, :expires, :now)""")
                .param("hash", Tokens.hash(code)).param("user", userId).param("client", request.client_id())
                .param("redirect", request.redirect_uri()).param("challenge", request.code_challenge())
                .param("jkt", request.dpop_jkt()).param("resources", request.resource().toArray(String[]::new))
                .param("scopes", scopes.toArray(String[]::new)).param("name", deviceName)
                .param("expires", ts(expiresAt)).param("now", ts(now)).update();
        return code;
    }

    /** The code's row, locked for the exchange, whatever its state (the caller decides: expired, reused, …). */
    public Optional<Code> lock(String code) {
        if (!Tokens.wellFormed(code)) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT code_hash, user_id, client_id, redirect_uri, code_challenge, dpop_jkt, resources, scopes,
                    device_name, expires_at, consumed_at, grant_id
                FROM oauth_authorization_code WHERE code_hash = :hash FOR UPDATE""")
                .param("hash", Tokens.hash(code))
                .query((rs, n) -> new Code(rs.getBytes("code_hash"), rs.getObject("user_id", UUID.class),
                        rs.getString("client_id"), rs.getString("redirect_uri"), rs.getString("code_challenge"),
                        rs.getString("dpop_jkt"), textArray(rs, "resources"), textArray(rs, "scopes"),
                        rs.getString("device_name"), instant(rs, "expires_at"), instant(rs, "consumed_at"),
                        rs.getObject("grant_id", UUID.class)))
                .optional();
    }

    public void consume(byte[] hash, UUID grantId, Instant now) {
        jdbc.sql("UPDATE oauth_authorization_code SET consumed_at = :now, grant_id = :grant WHERE code_hash = :hash")
                .param("hash", hash).param("grant", grantId).param("now", ts(now)).update();
    }

    /** Marks a code burnt without a grant (a failed exchange must not leave it usable). */
    public void burn(byte[] hash, Instant now) {
        jdbc.sql("UPDATE oauth_authorization_code SET consumed_at = coalesce(consumed_at, :now) WHERE code_hash = :hash")
                .param("hash", hash).param("now", ts(now)).update();
    }

    public int deleteStale(Instant cutoff) {
        return jdbc.sql("DELETE FROM oauth_authorization_code WHERE expires_at < :cutoff")
                .param("cutoff", ts(cutoff)).update();
    }
}
