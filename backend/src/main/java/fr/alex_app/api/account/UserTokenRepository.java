package fr.alex_app.api.account;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import fr.alex_app.api.common.Tokens;

/** eactes.user_token: single-use links sent by email. Only the hash is stored. */
@Repository
public class UserTokenRepository {

    public enum Purpose { VERIFY_EMAIL, RESET_PASSWORD, DELETE_ACCOUNT }

    private final JdbcClient jdbc;

    public UserTokenRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A new token for (user, purpose); the previous live ones for the same purpose stop working. */
    public String issue(UUID userId, Purpose purpose, Duration ttl, Instant now) {
        jdbc.sql("UPDATE user_token SET consumed_at = :now WHERE user_id = :user AND purpose = :purpose AND consumed_at IS NULL")
                .param("user", userId).param("purpose", purpose.name()).param("now", ts(now)).update();
        String token = Tokens.newToken();
        jdbc.sql("""
                INSERT INTO user_token (user_id, purpose, token_hash, expires_at, created_at)
                VALUES (:user, :purpose, :hash, :expires, :now)""")
                .param("user", userId).param("purpose", purpose.name()).param("hash", Tokens.hash(token))
                .param("expires", ts(now.plus(ttl))).param("now", ts(now)).update();
        return token;
    }

    /**
     * Consumes a live token of this purpose and returns its user. Unknown, used, expired or other-purpose tokens all
     * give empty. Call inside a transaction: if it rolls back, the token stays usable.
     */
    public Optional<UUID> consume(String token, Purpose purpose, Instant now) {
        if (!Tokens.wellFormed(token)) {
            return Optional.empty();
        }
        return jdbc.sql("""
                UPDATE user_token SET consumed_at = :now
                WHERE token_hash = :hash AND purpose = :purpose AND consumed_at IS NULL AND expires_at > :now
                RETURNING user_id""")
                .param("hash", Tokens.hash(token)).param("purpose", purpose.name()).param("now", ts(now))
                .query(UUID.class).optional();
    }

    public int deleteStale(Instant cutoff) {
        return jdbc.sql("DELETE FROM user_token WHERE expires_at < :cutoff OR consumed_at < :cutoff")
                .param("cutoff", ts(cutoff)).update();
    }
}
