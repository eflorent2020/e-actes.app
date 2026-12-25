package fr.alex_app.api.account;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.textArray;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import fr.alex_app.api.common.Tokens;

/** eactes.user_session: website sessions (the HttpOnly cookie). Only the hash of the cookie value is stored. */
@Repository
public class SessionRepository {

    /** A live session with what the request needs about its user. */
    public record Session(long id, UUID userId, String email, List<String> roles, Instant lastSeenAt) {
    }

    private final JdbcClient jdbc;

    public SessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public String create(UUID userId, String userAgent, Duration ttl, Instant now) {
        String token = Tokens.newToken();
        jdbc.sql("""
                INSERT INTO user_session (user_id, token_hash, user_agent, created_at, last_seen_at, expires_at)
                VALUES (:user, :hash, :ua, :now, :now, :expires)""")
                .param("user", userId).param("hash", Tokens.hash(token)).param("ua", truncate(userAgent))
                .param("now", ts(now)).param("expires", ts(now.plus(ttl))).update();
        return token;
    }

    /** The live session of a cookie value, if any (only confirmed accounts ever get a session). */
    public Optional<Session> find(String token, Instant now) {
        if (!Tokens.wellFormed(token)) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT s.id, s.user_id, s.last_seen_at, u.email, u.roles
                FROM user_session s JOIN app_user u ON u.id = s.user_id
                WHERE s.token_hash = :hash AND s.expires_at > :now AND u.email_verified_at IS NOT NULL""")
                .param("hash", Tokens.hash(token)).param("now", ts(now))
                .query((rs, row) -> new Session(rs.getLong("id"), rs.getObject("user_id", UUID.class),
                        rs.getString("email"), textArray(rs, "roles"), instant(rs, "last_seen_at")))
                .optional();
    }

    /** Sliding expiry, written at most once an hour per session (not on every request). */
    public void touch(long sessionId, Duration ttl, Instant now) {
        jdbc.sql("""
                UPDATE user_session SET last_seen_at = :now, expires_at = :expires
                WHERE id = :id AND last_seen_at < :threshold""")
                .param("id", sessionId).param("now", ts(now)).param("expires", ts(now.plus(ttl)))
                .param("threshold", ts(now.minus(Duration.ofHours(1)))).update();
    }

    public void delete(long sessionId) {
        jdbc.sql("DELETE FROM user_session WHERE id = :id").param("id", sessionId).update();
    }

    /** Every session of the user, except `keepSessionId` when not null (the one changing the password). */
    public void deleteAllForUser(UUID userId, Long keepSessionId) {
        jdbc.sql("DELETE FROM user_session WHERE user_id = :user AND (CAST(:keep AS bigint) IS NULL OR id <> :keep)")
                .param("user", userId).param("keep", keepSessionId).update();
    }

    public int deleteExpired(Instant now) {
        return jdbc.sql("DELETE FROM user_session WHERE expires_at < :now").param("now", ts(now)).update();
    }

    private static String truncate(String userAgent) {
        if (userAgent == null) {
            return null;
        }
        return userAgent.length() <= 256 ? userAgent : userAgent.substring(0, 256);
    }
}
