package fr.alex_app.api.account;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.textArray;
import static fr.alex_app.api.common.Sql.ts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** eactes.app_user. Emails reach this class already normalized (trimmed, lower-case). */
@Repository
public class UserRepository {

    public record User(UUID id, String email, String passwordHash, List<String> roles, String locale,
            Instant emailVerifiedAt, Instant passwordChangedAt, Instant lastLoginAt, int failedLoginCount,
            Instant lockedUntil, Instant createdAt) {

        public boolean verified() {
            return emailVerifiedAt != null;
        }

        public boolean lockedAt(Instant now) {
            return lockedUntil != null && lockedUntil.isAfter(now);
        }
    }

    private static final String COLUMNS = "id, email, password_hash, roles, locale, email_verified_at, "
            + "password_changed_at, last_login_at, failed_login_count, locked_until, created_at";

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<User> findByEmail(String email) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM app_user WHERE email = :email")
                .param("email", email).query(UserRepository::map).optional();
    }

    public Optional<User> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM app_user WHERE id = :id")
                .param("id", id).query(UserRepository::map).optional();
    }

    /** Row lock for the rest of the transaction (login counters, role changes). */
    public Optional<User> lockById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM app_user WHERE id = :id FOR UPDATE")
                .param("id", id).query(UserRepository::map).optional();
    }

    public UUID insert(String email, String passwordHash, String locale, Instant now) {
        return jdbc.sql("""
                INSERT INTO app_user (email, password_hash, locale, terms_accepted_at, password_changed_at, created_at, updated_at)
                VALUES (:email, :hash, :locale, :now, :now, :now, :now)
                ON CONFLICT (email) DO NOTHING
                RETURNING id""")
                .param("email", email).param("hash", passwordHash).param("locale", locale).param("now", ts(now))
                .query(UUID.class).optional().orElse(null);
    }

    public void markVerified(UUID id, Instant now) {
        jdbc.sql("UPDATE app_user SET email_verified_at = coalesce(email_verified_at, :now), updated_at = :now WHERE id = :id")
                .param("id", id).param("now", ts(now)).update();
    }

    public void recordLoginSuccess(UUID id, Instant now) {
        jdbc.sql("""
                UPDATE app_user SET last_login_at = :now, failed_login_count = 0, locked_until = NULL, updated_at = :now
                WHERE id = :id""")
                .param("id", id).param("now", ts(now)).update();
    }

    /** One more failure; the `maxFailures`-th locks the account until `lockUntil` and restarts the count. */
    public void recordLoginFailure(UUID id, int maxFailures, Instant lockUntil, Instant now) {
        jdbc.sql("""
                UPDATE app_user SET
                    locked_until = CASE WHEN failed_login_count + 1 >= :max THEN :lockUntil ELSE locked_until END,
                    failed_login_count = CASE WHEN failed_login_count + 1 >= :max THEN 0 ELSE failed_login_count + 1 END,
                    updated_at = :now
                WHERE id = :id""")
                .param("id", id).param("max", maxFailures).param("lockUntil", ts(lockUntil)).param("now", ts(now))
                .update();
    }

    public void updatePassword(UUID id, String passwordHash, Instant now) {
        jdbc.sql("""
                UPDATE app_user SET password_hash = :hash, password_changed_at = :now, failed_login_count = 0,
                    locked_until = NULL, updated_at = :now
                WHERE id = :id""")
                .param("id", id).param("hash", passwordHash).param("now", ts(now)).update();
    }

    public void rehashPassword(UUID id, String passwordHash) {
        jdbc.sql("UPDATE app_user SET password_hash = :hash WHERE id = :id")
                .param("id", id).param("hash", passwordHash).update();
    }

    public void setRoles(UUID id, List<String> roles, Instant now) {
        jdbc.sql("UPDATE app_user SET roles = CAST(:roles AS text[]), updated_at = :now WHERE id = :id")
                .param("id", id).param("roles", roles.toArray(String[]::new)).param("now", ts(now)).update();
    }

    public void delete(UUID id) {
        jdbc.sql("DELETE FROM app_user WHERE id = :id").param("id", id).update();
    }

    public List<User> list(String emailFragment, String role, int page, int size) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM app_user WHERE " + FILTER
                + " ORDER BY created_at DESC, id LIMIT :size OFFSET :offset")
                .param("q", likePattern(emailFragment)).param("role", role)
                .param("size", size).param("offset", (long) page * size)
                .query(UserRepository::map).list();
    }

    public long count(String emailFragment, String role) {
        return jdbc.sql("SELECT count(*) FROM app_user WHERE " + FILTER)
                .param("q", likePattern(emailFragment)).param("role", role)
                .query(Long.class).single();
    }

    /** Unconfirmed accounts older than the cutoff (retention). */
    public int deleteUnverifiedBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM app_user WHERE email_verified_at IS NULL AND created_at < :cutoff")
                .param("cutoff", ts(cutoff)).update();
    }

    private static final String FILTER = "(CAST(:q AS text) IS NULL OR email LIKE :q ESCAPE '\\') "
            + "AND (CAST(:role AS text) IS NULL OR CAST(:role AS text) = ANY (roles))";

    /** `%fragment%` with LIKE wildcards in the fragment escaped (they are searched literally). */
    static String likePattern(String fragment) {
        if (fragment == null || fragment.isBlank()) {
            return null;
        }
        String escaped = fragment.strip().toLowerCase(java.util.Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }

    static User map(ResultSet rs, int row) throws SQLException {
        return new User(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("password_hash"),
                textArray(rs, "roles"), rs.getString("locale"), instant(rs, "email_verified_at"),
                instant(rs, "password_changed_at"), instant(rs, "last_login_at"), rs.getInt("failed_login_count"),
                instant(rs, "locked_until"), instant(rs, "created_at"));
    }
}
