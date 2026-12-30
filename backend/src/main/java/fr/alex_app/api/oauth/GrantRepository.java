package fr.alex_app.api.oauth;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.textArray;
import static fr.alex_app.api.common.Sql.ts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** alex.oauth_grant: one approved installation of the desktop app ("connected device"). */
@Repository
public class GrantRepository {

    public record Grant(UUID id, UUID userId, String clientId, String deviceName, String dpopJkt,
            List<String> resources, List<String> scopes, Instant createdAt, Instant lastUsedAt, Instant expiresAt,
            Instant revokedAt) {

        public boolean liveAt(Instant now) {
            return revokedAt == null && expiresAt.isAfter(now);
        }
    }

    private static final String COLUMNS = "id, user_id, client_id, device_name, dpop_jkt, resources, scopes, "
            + "created_at, last_used_at, expires_at, revoked_at";

    private final JdbcClient jdbc;

    /**
     * A grant was revoked, inside the revoking transaction: the backup reacts (rotation required, pairings
     * cancelled, wipe flag, email) in the same transaction.
     */
    public record Revoked(UUID grantId, String reason, boolean wipe) {
    }

    private final ApplicationEventPublisher events;

    public GrantRepository(JdbcClient jdbc, ApplicationEventPublisher events) {
        this.events = events;
        this.jdbc = jdbc;
    }

    public UUID create(UUID userId, String clientId, String deviceName, String jkt, List<String> resources,
            List<String> scopes, Instant expiresAt, Instant now) {
        return jdbc.sql("""
                INSERT INTO oauth_grant (user_id, client_id, device_name, dpop_jkt, resources, scopes, created_at,
                    last_used_at, expires_at)
                VALUES (:user, :client, :name, :jkt, CAST(:resources AS text[]), CAST(:scopes AS text[]), :now, :now, :expires)
                RETURNING id""")
                .param("user", userId).param("client", clientId).param("name", deviceName).param("jkt", jkt)
                .param("resources", resources.toArray(String[]::new)).param("scopes", scopes.toArray(String[]::new))
                .param("now", ts(now)).param("expires", ts(expiresAt))
                .query(UUID.class).single();
    }

    /**
     * The grant a new consent renews instead of creating another one: same account, same client, same DPoP key, not
     * revoked (expired is fine: it is deleted 30 days after expiry). The most recent one if older versions left
     * several. Locked.
     */
    public Optional<Grant> lockRenewable(UUID userId, String clientId, String jkt) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM oauth_grant WHERE user_id = :user AND client_id = :client "
                + "AND dpop_jkt = :jkt AND revoked_at IS NULL ORDER BY created_at DESC LIMIT 1 FOR UPDATE")
                .param("user", userId).param("client", clientId).param("jkt", jkt).query(GrantRepository::map).optional();
    }

    /**
     * Renews a grant on a new consent: same identifier (the device keeps its identity, e.g. its place in the backup's
     * keyring), resources and scopes added to what it had, new name and a full lifetime again.
     */
    public void renew(UUID id, String deviceName, List<String> resources, List<String> scopes, Instant expiresAt, Instant now) {
        jdbc.sql("""
                UPDATE oauth_grant SET device_name = :name,
                    resources = ARRAY(SELECT DISTINCT unnest(resources || CAST(:resources AS text[])) ORDER BY 1),
                    scopes = ARRAY(SELECT DISTINCT unnest(scopes || CAST(:scopes AS text[])) ORDER BY 1),
                    expires_at = :expires, last_used_at = :now
                WHERE id = :id""")
                .param("id", id).param("name", deviceName).param("resources", resources.toArray(String[]::new))
                .param("scopes", scopes.toArray(String[]::new)).param("expires", ts(expiresAt)).param("now", ts(now))
                .update();
    }

    public Optional<Grant> lock(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM oauth_grant WHERE id = :id FOR UPDATE")
                .param("id", id).query(GrantRepository::map).optional();
    }

    public List<Grant> listForUser(UUID userId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM oauth_grant WHERE user_id = :user "
                + "ORDER BY (revoked_at IS NULL) DESC, last_used_at DESC")
                .param("user", userId).query(GrantRepository::map).list();
    }

    public boolean liveWithKey(UUID userId, String jkt, Instant now) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM oauth_grant
                WHERE user_id = :user AND dpop_jkt = :jkt AND revoked_at IS NULL AND expires_at > :now)""")
                .param("user", userId).param("jkt", jkt).param("now", ts(now)).query(Boolean.class).single();
    }

    /** Used now: the device's expiry moves forward (it expires after a while unused). */
    public void touch(UUID id, Instant expiresAt, Instant now) {
        jdbc.sql("UPDATE oauth_grant SET last_used_at = :now, expires_at = greatest(expires_at, :expires) WHERE id = :id")
                .param("id", id).param("now", ts(now)).param("expires", ts(expiresAt)).update();
    }

    /** Why this device was revoked (USER, PASSWORD_CHANGED, SIGN_OUT…), null if it was not. */
    public String revokedReason(UUID id) {
        return jdbc.sql("SELECT revoked_reason FROM oauth_grant WHERE id = :id").param("id", id).query(String.class)
                .optional().orElse(null);
    }

    /** Revokes one grant (its refresh tokens die with it: they are only valid while the grant is live). */
    public boolean revoke(UUID id, String reason, Instant now) {
        boolean done = jdbc.sql("UPDATE oauth_grant SET revoked_at = :now, revoked_reason = :reason WHERE id = :id AND revoked_at IS NULL")
                .param("id", id).param("reason", reason).param("now", ts(now)).update() > 0;
        if (done) {
            events.publishEvent(new Revoked(id, reason, false));
        }
        return done;
    }

    public boolean revokeForUser(UUID id, UUID userId, String reason, Instant now) {
        return revokeForUser(id, userId, reason, false, now);
    }

    /** @param wipe also ask the device to erase its vault, should it connect again (backup) */
    public boolean revokeForUser(UUID id, UUID userId, String reason, boolean wipe, Instant now) {
        boolean done = jdbc.sql("""
                UPDATE oauth_grant SET revoked_at = coalesce(revoked_at, :now), revoked_reason = coalesce(revoked_reason, :reason),
                    wipe_requested = wipe_requested OR :wipe
                WHERE id = :id AND user_id = :user""")
                .param("id", id).param("user", userId).param("reason", reason).param("wipe", wipe).param("now", ts(now)).update() > 0;
        if (done) {
            events.publishEvent(new Revoked(id, reason, wipe));
        }
        return done;
    }

    /** Was this revoked device asked to erase its vault (backup)? */
    public boolean wipeRequested(UUID id) {
        return jdbc.sql("SELECT wipe_requested FROM oauth_grant WHERE id = :id").param("id", id).query(Boolean.class).optional().orElse(false);
    }

    public void revokeAllForUser(UUID userId, String reason, Instant now) {
        jdbc.sql("UPDATE oauth_grant SET revoked_at = :now, revoked_reason = :reason WHERE user_id = :user AND revoked_at IS NULL")
                .param("user", userId).param("reason", reason).param("now", ts(now)).update();
    }

    public int deleteOld(Instant cutoff) {
        return jdbc.sql("DELETE FROM oauth_grant WHERE expires_at < :cutoff OR revoked_at < :cutoff")
                .param("cutoff", ts(cutoff)).update();
    }

    static Grant map(ResultSet rs, int row) throws SQLException {
        return new Grant(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                rs.getString("client_id"), rs.getString("device_name"), rs.getString("dpop_jkt"),
                textArray(rs, "resources"), textArray(rs, "scopes"), instant(rs, "created_at"),
                instant(rs, "last_used_at"), instant(rs, "expires_at"), instant(rs, "revoked_at"));
    }
}
