package fr.alex_app.api.llm.auth;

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

/** alex.llm_api_key: only the SHA-256 of a key is stored, with a displayable prefix. */
@Repository
public class ApiKeyRepository {

    public enum Kind {
        PERSONAL, DEVICE
    }

    public record ApiKey(UUID id, UUID userId, String name, String prefix, Kind kind, UUID grantId, UUID replacesId,
            Long monthlyBudgetMicroEur, List<String> allowedRoutes, Instant createdAt, Instant lastUsedAt,
            Instant expiresAt, Instant revokedAt, String revokedReason) {

        public boolean liveAt(Instant now) {
            return revokedAt == null && expiresAt.isAfter(now);
        }
    }

    /** A key looked up by its hash, with what the filter needs about its account. */
    public record Caller(ApiKey key, String email, List<String> roles, boolean verified, boolean suspended) {
    }

    private final JdbcClient jdbc;

    public ApiKeyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Caller> findByHash(byte[] hash) {
        return jdbc.sql("""
                SELECT k.*, u.email, u.roles, (u.email_verified_at IS NOT NULL) AS verified,
                       COALESCE(l.suspended, false) AS suspended
                FROM llm_api_key k JOIN app_user u ON u.id = k.user_id
                LEFT JOIN llm_user_limit l ON l.user_id = k.user_id WHERE k.key_hash = :hash""")
                .param("hash", hash)
                .query((rs, n) -> new Caller(map(rs, n), rs.getString("email"), textArray(rs, "roles"),
                        rs.getBoolean("verified"), rs.getBoolean("suspended")))
                .optional();
    }

    public List<ApiKey> forUser(UUID userId) {
        return jdbc.sql("SELECT * FROM llm_api_key WHERE user_id = :u ORDER BY (revoked_at IS NULL) DESC, created_at DESC")
                .param("u", userId).query(this::map).list();
    }

    public Optional<ApiKey> find(UUID userId, UUID id) {
        return jdbc.sql("SELECT * FROM llm_api_key WHERE user_id = :u AND id = :id").param("u", userId)
                .param("id", id).query(this::map).optional();
    }

    public int activeCount(UUID userId, Instant now) {
        return jdbc.sql("SELECT count(*) FROM llm_api_key WHERE user_id = :u AND revoked_at IS NULL AND expires_at > :now")
                .param("u", userId).param("now", ts(now)).query(Integer.class).single();
    }

    /** The live device keys of a grant, newest first. */
    public List<ApiKey> forGrant(UUID grantId, Instant now) {
        return jdbc.sql("""
                SELECT * FROM llm_api_key WHERE grant_id = :g AND revoked_at IS NULL AND expires_at > :now
                ORDER BY created_at DESC""")
                .param("g", grantId).param("now", ts(now)).query(this::map).list();
    }

    public void insert(UUID id, UUID userId, String name, byte[] hash, String prefix, Kind kind, UUID grantId,
            UUID replacesId, Long budget, List<String> routes, Instant expiresAt, Instant now) {
        jdbc.sql("""
                INSERT INTO llm_api_key (id, user_id, name, key_hash, key_prefix, kind, grant_id, replaces_id,
                    monthly_budget_micro_eur, allowed_routes, created_at, expires_at)
                VALUES (:id, :u, :name, :hash, :prefix, :kind, :grant, :replaces, :budget,
                    CAST(:routes AS text[]), :now, :expires)""")
                .param("id", id).param("u", userId).param("name", name).param("hash", hash).param("prefix", prefix)
                .param("kind", kind.name()).param("grant", grantId).param("replaces", replacesId)
                .param("budget", budget).param("routes", routes == null ? null : array(routes))
                .param("now", ts(now)).param("expires", ts(expiresAt)).update();
    }

    public void update(UUID id, String name, Long budget, List<String> routes) {
        jdbc.sql("""
                UPDATE llm_api_key SET name = :name, monthly_budget_micro_eur = :budget,
                    allowed_routes = CAST(:routes AS text[]) WHERE id = :id""")
                .param("id", id).param("name", name).param("budget", budget)
                .param("routes", routes == null ? null : array(routes)).update();
    }

    public void shortenExpiry(UUID id, Instant expiresAt) {
        jdbc.sql("UPDATE llm_api_key SET expires_at = LEAST(expires_at, :e) WHERE id = :id")
                .param("id", id).param("e", ts(expiresAt)).update();
    }

    public int revoke(UUID id, String reason, Instant now) {
        return jdbc.sql("UPDATE llm_api_key SET revoked_at = :now, revoked_reason = :r WHERE id = :id AND revoked_at IS NULL")
                .param("id", id).param("r", reason).param("now", ts(now)).update();
    }

    public int revokeGrant(UUID grantId, String reason, Instant now) {
        return jdbc.sql("""
                UPDATE llm_api_key SET revoked_at = :now, revoked_reason = :r
                WHERE grant_id = :g AND revoked_at IS NULL""")
                .param("g", grantId).param("r", reason).param("now", ts(now)).update();
    }

    public void touch(UUID id, Instant now) {
        jdbc.sql("UPDATE llm_api_key SET last_used_at = :now WHERE id = :id AND (last_used_at IS NULL OR last_used_at < :min)")
                .param("id", id).param("now", ts(now)).param("min", ts(now.minusSeconds(60))).update();
    }

    private ApiKey map(ResultSet rs, int n) throws SQLException {
        return new ApiKey(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class), rs.getString("name"),
                rs.getString("key_prefix"), Kind.valueOf(rs.getString("kind")), rs.getObject("grant_id", UUID.class),
                rs.getObject("replaces_id", UUID.class), (Long) rs.getObject("monthly_budget_micro_eur"),
                rs.getArray("allowed_routes") == null ? null : textArray(rs, "allowed_routes"),
                instant(rs, "created_at"), instant(rs, "last_used_at"), instant(rs, "expires_at"),
                instant(rs, "revoked_at"), rs.getString("revoked_reason"));
    }

    private static String array(List<String> values) {
        return "{" + String.join(",", values.stream().map(v -> "\"" + v.replace("\"", "") + "\"").toList()) + "}";
    }
}
