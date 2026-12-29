package fr.alex_app.api.assistance;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** alex.assistance_request: the remote assistance sessions asked by customers, and what became of them. */
@Repository
class AssistanceRepository {

    /** A request; `email` and `company` are filled for the console only. */
    record Request(UUID id, UUID userId, String rustdeskId, String reason, Instant createdAt, Instant expiresAt,
            Instant cancelledAt, Instant startedAt, String startedBy, Instant endedAt, String email, String company) {

        /** Waiting for an administrator: neither cancelled, nor started, nor expired. */
        boolean open(Instant now) {
            return cancelledAt == null && startedAt == null && endedAt == null && expiresAt.isAfter(now);
        }
    }

    private static final String SELECT = """
            SELECT r.id, r.user_id, r.rustdesk_id, r.reason, r.created_at, r.expires_at, r.cancelled_at, r.started_at,
                   a.email AS started_by, r.ended_at, u.email, b.company
            FROM assistance_request r
            JOIN app_user u ON u.id = r.user_id
            LEFT JOIN app_user a ON a.id = r.started_by
            LEFT JOIN billing_profile b ON b.user_id = r.user_id
            """;

    private final JdbcClient jdbc;

    AssistanceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A new request; the customer's other open requests are closed (one at a time). */
    Request create(UUID userId, String rustdeskId, String reason, Instant now, Instant expiresAt) {
        jdbc.sql("""
                UPDATE assistance_request SET cancelled_at = :now
                WHERE user_id = :user AND cancelled_at IS NULL AND started_at IS NULL AND expires_at > :now""")
                .param("user", userId).param("now", ts(now)).update();
        UUID id = jdbc.sql("""
                INSERT INTO assistance_request (user_id, rustdesk_id, reason, consented_at, created_at, expires_at)
                VALUES (:user, :rid, :reason, :now, :now, :expires) RETURNING id""")
                .param("user", userId).param("rid", rustdeskId).param("reason", reason).param("now", ts(now))
                .param("expires", ts(expiresAt)).query(UUID.class).single();
        return find(id).orElseThrow();
    }

    Optional<Request> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE r.id = :id").param("id", id).query(AssistanceRepository::row).optional();
    }

    List<Request> ofUser(UUID userId, int limit) {
        return jdbc.sql(SELECT + " WHERE r.user_id = :user ORDER BY r.created_at DESC LIMIT :limit")
                .param("user", userId).param("limit", limit).query(AssistanceRepository::row).list();
    }

    List<Request> recent(int limit) {
        return jdbc.sql(SELECT + " ORDER BY r.created_at DESC LIMIT :limit").param("limit", limit)
                .query(AssistanceRepository::row).list();
    }

    /** Cancelled by its customer, while nobody has connected yet. */
    boolean cancel(UUID id, UUID userId, Instant now) {
        return jdbc.sql("""
                UPDATE assistance_request SET cancelled_at = :now
                WHERE id = :id AND user_id = :user AND cancelled_at IS NULL AND started_at IS NULL""")
                .param("id", id).param("user", userId).param("now", ts(now)).update() == 1;
    }

    /** An administrator connects: only to an open request. */
    boolean start(UUID id, UUID adminId, Instant now) {
        return jdbc.sql("""
                UPDATE assistance_request SET started_at = :now, started_by = :admin
                WHERE id = :id AND cancelled_at IS NULL AND started_at IS NULL AND expires_at > :now""")
                .param("id", id).param("admin", adminId).param("now", ts(now)).update() == 1;
    }

    boolean end(UUID id, Instant now) {
        return jdbc.sql("""
                UPDATE assistance_request SET ended_at = :now
                WHERE id = :id AND started_at IS NOT NULL AND ended_at IS NULL""")
                .param("id", id).param("now", ts(now)).update() == 1;
    }

    private static Request row(ResultSet rs, int n) throws SQLException {
        return new Request(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                rs.getString("rustdesk_id"), rs.getString("reason"), instant(rs, "created_at"),
                instant(rs, "expires_at"), instant(rs, "cancelled_at"), instant(rs, "started_at"),
                rs.getString("started_by"), instant(rs, "ended_at"), rs.getString("email"), rs.getString("company"));
    }
}
