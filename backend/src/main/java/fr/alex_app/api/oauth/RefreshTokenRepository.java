package fr.alex_app.api.oauth;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import fr.alex_app.api.common.Tokens;

/** eactes.oauth_refresh_token: the rotation chain of each grant. Only hashes are stored. */
@Repository
public class RefreshTokenRepository {

    public record RefreshToken(byte[] hash, UUID grantId, Instant expiresAt, Instant usedAt) {
    }

    private final JdbcClient jdbc;

    public RefreshTokenRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public String issue(UUID grantId, Instant expiresAt, Instant now) {
        String token = Tokens.newToken();
        jdbc.sql("INSERT INTO oauth_refresh_token (token_hash, grant_id, created_at, expires_at) VALUES (:hash, :grant, :now, :expires)")
                .param("hash", Tokens.hash(token)).param("grant", grantId).param("now", ts(now))
                .param("expires", ts(expiresAt)).update();
        return token;
    }

    /** Every refresh token of a grant goes (renewed grant: the device continues with the new chain only). */
    public void deleteForGrant(UUID grantId) {
        jdbc.sql("DELETE FROM oauth_refresh_token WHERE grant_id = :grant").param("grant", grantId).update();
    }

    public Optional<RefreshToken> lock(String token) {
        if (!Tokens.wellFormed(token)) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT token_hash, grant_id, expires_at, used_at FROM oauth_refresh_token WHERE token_hash = :hash FOR UPDATE")
                .param("hash", Tokens.hash(token))
                .query((rs, n) -> new RefreshToken(rs.getBytes("token_hash"), rs.getObject("grant_id", UUID.class),
                        instant(rs, "expires_at"), instant(rs, "used_at")))
                .optional();
    }

    public Optional<UUID> grantOf(String token) {
        if (!Tokens.wellFormed(token)) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT grant_id FROM oauth_refresh_token WHERE token_hash = :hash")
                .param("hash", Tokens.hash(token)).query(UUID.class).optional();
    }

    public void markUsed(byte[] hash, Instant now) {
        jdbc.sql("UPDATE oauth_refresh_token SET used_at = :now WHERE token_hash = :hash")
                .param("hash", hash).param("now", ts(now)).update();
    }

    /**
     * Only expired tokens: a rotated (used) one stays until its expiry, so presenting a stolen copy still revokes
     * the grant instead of answering a plain "unknown token".
     */
    public int deleteStale(Instant cutoff) {
        return jdbc.sql("DELETE FROM oauth_refresh_token WHERE expires_at < :cutoff")
                .param("cutoff", ts(cutoff)).update();
    }
}
