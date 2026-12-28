package fr.alex_app.api.backup;

import fr.alex_app.api.mail.Outbox;
import static fr.alex_app.api.backup.BackupDtos.b64;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import fr.alex_app.api.backup.BackupDtos.AccountBackup;
import fr.alex_app.api.backup.BackupDtos.Confirmation;
import fr.alex_app.api.backup.BackupDtos.CreateVaultRequest;
import fr.alex_app.api.backup.BackupDtos.QuarantineState;
import fr.alex_app.api.backup.BackupDtos.QuarantinedEntry;
import fr.alex_app.api.backup.BackupDtos.Quarantined;
import fr.alex_app.api.backup.auth.BackupPrincipal;
import fr.alex_app.api.backup.auth.ClientVersion;
import fr.alex_app.api.common.ApiException;

/**
 * What a device cannot do alone (plugin's BACKUP-SPEC.md §7.6): replacing or deleting the mirror is asked from a
 * device and executed only once confirmed on the site (session); a quarantined mass destruction is confirmed or
 * restored from the site, the restoring itself done by a device (only a device holds the keys).
 */
@Service
public class ConfirmationService {

    static final Duration VALIDITY = Duration.ofDays(7);

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final VaultService vaults;
    private final BackupMaintenance maintenance;
    private final JsonMapper json;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final BackupAlerts alerts;
    private final BackupOverview overview;

    public ConfirmationService(JdbcClient jdbc, BackupRls rls, VaultService vaults, BackupMaintenance maintenance, JsonMapper json,
            ApplicationEventPublisher events, Clock clock, BackupAlerts alerts, BackupOverview overview) {
        this.alerts = alerts;
        this.overview = overview;
        this.jdbc = jdbc;
        this.rls = rls;
        this.vaults = vaults;
        this.maintenance = maintenance;
        this.json = json;
        this.events = events;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- device: ask

    /** POST /vault:replace: the new mirror is checked now (keyring, keys), created once confirmed. */
    @Transactional
    public Confirmation askReplace(BackupPrincipal who, CreateVaultRequest req) {
        rls.bind(who.userId());
        requireMirror(who.userId());
        vaults.checkNew(who, req);
        return ask(who, "REPLACE", write(req));
    }

    /** DELETE /vault. */
    @Transactional
    public Confirmation askDelete(BackupPrincipal who) {
        rls.bind(who.userId());
        requireMirror(who.userId());
        return ask(who, "DELETE", null);
    }

    @Transactional(readOnly = true)
    public Confirmation status(BackupPrincipal who, UUID id) {
        rls.bind(who.userId());
        return find(who.userId(), id);
    }

    private Confirmation ask(BackupPrincipal who, String kind, String payload) {
        Instant now = clock.instant();
        // one request of each kind at a time: a new one replaces the previous
        jdbc.sql("UPDATE backup_confirmation SET status = 'CANCELLED' WHERE user_id = :user AND status = 'PENDING'")
                .param("user", who.userId()).update();
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO backup_confirmation (id, user_id, kind, grant_id, payload, expires_at, created_at)
                VALUES (:id, :user, :kind, :grant, CAST(:payload AS jsonb), :exp, :now)""")
                .param("id", id).param("user", who.userId()).param("kind", kind).param("grant", who.grantId())
                .param("payload", payload).param("exp", ts(now.plus(VALIDITY))).param("now", ts(now)).update();
        return find(who.userId(), id);
    }

    // ---------------------------------------------------------------- site: confirm, cancel

    @Transactional(readOnly = true)
    public AccountBackup account(UUID userId) {
        rls.bind(userId);
        boolean mirror = jdbc.sql("SELECT EXISTS (SELECT 1 FROM backup_vault WHERE user_id = :user)").param("user", userId)
                .query(Boolean.class).single();
        List<Confirmation> pending = jdbc.sql("""
                SELECT id, kind, status, expires_at FROM backup_confirmation
                WHERE user_id = :user AND status = 'PENDING' AND expires_at > :now ORDER BY created_at""")
                .param("user", userId).param("now", ts(clock.instant())).query(ConfirmationService::row).list();
        Quarantined q = jdbc.sql("""
                SELECT v.quarantine_n, v.quarantine_decision,
                    (SELECT COALESCE(SUM(c.destroyed), 0) FROM backup_commit c WHERE c.user_id = v.user_id AND c.n >= v.quarantine_n) AS files,
                    (SELECT c.created_at FROM backup_commit c WHERE c.user_id = v.user_id AND c.n = v.quarantine_n) AS since
                FROM backup_vault v WHERE v.user_id = :user AND v.quarantine_n IS NOT NULL""")
                .param("user", userId)
                .query((rs, n) -> new Quarantined(rs.getLong(1), rs.getString(2), rs.getInt(3),
                        rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant()))
                .optional().orElse(null);
        Instant purgeAfter = jdbc.sql("SELECT purge_after FROM backup_retention WHERE user_id = :user")
                .param("user", userId).query((rs, n) -> rs.getTimestamp(1).toInstant()).optional().orElse(null);
        if (!mirror) {
            return new AccountBackup(false, pending, q, null, List.of(), List.of(), overview.events(userId), List.of(),
                    purgeAfter);
        }
        return new AccountBackup(true, pending, q, overview.vault(userId), overview.devices(userId), overview.usage(userId),
                overview.events(userId), overview.pairings(userId), purgeAfter);
    }

    /** The lawyer confirms: the replacement or the deletion is executed now. */
    @Transactional
    public void confirm(UUID userId, UUID id) {
        rls.bind(userId);
        var c = jdbc.sql("""
                SELECT kind, grant_id, payload::text FROM backup_confirmation
                WHERE user_id = :user AND id = :id AND status = 'PENDING' AND expires_at > :now FOR UPDATE""")
                .param("user", userId).param("id", id).param("now", ts(clock.instant()))
                .query((rs, n) -> new Object[] {rs.getString(1), rs.getObject(2, UUID.class), rs.getString(3)}).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CONFIRMATION_NOT_FOUND", "No such request waiting for confirmation."));
        Instant now = clock.instant();
        // the asking device's plugin version, recorded on its last call (its row goes with the old mirror)
        String version = jdbc.sql("SELECT client_version FROM backup_device WHERE user_id = :user AND grant_id = :grant")
                .param("user", userId).param("grant", c[1]).query(String.class).optional().orElse("0.0.0");
        dropMirror(userId);
        if ("REPLACE".equals(c[0])) {
            ClientVersion client = new ClientVersion(version, 1, 1);
            vaults.create(new BackupPrincipal(userId, (UUID) c[1], client), read((String) c[2]));
            event(userId, "VAULT_REPLACED", (UUID) c[1], now);
            alerts.send(userId, Outbox.Template.BACKUP_VAULT_REPLACED, now);
        } else {
            event(userId, "VAULT_DELETED", (UUID) c[1], now);
        }
        jdbc.sql("UPDATE backup_confirmation SET status = 'CONFIRMED' WHERE user_id = :user AND id = :id")
                .param("user", userId).param("id", id).update();
    }

    @Transactional
    public void cancel(UUID userId, UUID id) {
        rls.bind(userId);
        jdbc.sql("UPDATE backup_confirmation SET status = 'CANCELLED' WHERE user_id = :user AND id = :id AND status = 'PENDING'")
                .param("user", userId).param("id", id).update();
    }

    /** The mirror's rows go (cascade from backup_vault); its S3 prefix is queued for erasing. */
    private void dropMirror(UUID userId) {
        jdbc.sql("""
                INSERT INTO backup_purge (storage_prefix) SELECT storage_prefix FROM backup_vault WHERE user_id = :user
                ON CONFLICT (storage_prefix) DO NOTHING""").param("user", userId).update();
        jdbc.sql("DELETE FROM backup_gc WHERE user_id = :user").param("user", userId).update();
        jdbc.sql("DELETE FROM backup_vault WHERE user_id = :user").param("user", userId).update();
        jdbc.sql("UPDATE backup_usage SET stored_bytes = 0 WHERE user_id = :user").param("user", userId).update();
        events.publishEvent(new BackupPurge.Queued());
    }

    // ---------------------------------------------------------------- quarantine

    /** Site: confirm the destruction (the replaced contents will be erased) or ask for the previous state back. */
    @Transactional
    public void decideQuarantine(UUID userId, long n, boolean restore) {
        rls.bind(userId);
        Long current = jdbc.sql("SELECT quarantine_n FROM backup_vault WHERE user_id = :user").param("user", userId)
                .query(Long.class).optional().orElse(null);
        if (current == null || current != n) {
            throw new ApiException(HttpStatus.NOT_FOUND, "QUARANTINE_NOT_FOUND", "No such quarantine.");
        }
        if (restore) {
            maintenance.requestRestore(userId);
        } else {
            maintenance.confirmQuarantine(userId);
        }
    }

    /** Device: the entries the quarantine touched, with their previous state (to re-commit it). Null: none. */
    @Transactional(readOnly = true)
    public QuarantineState quarantine(BackupPrincipal who) {
        rls.bind(who.userId());
        var q = jdbc.sql("SELECT quarantine_n, quarantine_decision FROM backup_vault WHERE user_id = :user AND quarantine_n IS NOT NULL")
                .param("user", who.userId()).query((rs, n) -> new Object[] {rs.getLong(1), rs.getString(2)}).optional().orElse(null);
        if (q == null) {
            return null;
        }
        List<QuarantinedEntry> entries = jdbc.sql("""
                SELECT file_id, revision, prev_revision, prev_commit_n, prev_epoch, prev_meta_ciphertext, prev_object_id, prev_deleted
                FROM backup_file WHERE user_id = :user AND commit_n >= :n AND prev_meta_ciphertext IS NOT NULL ORDER BY file_id""")
                .param("user", who.userId()).param("n", (long) q[0])
                .query((rs, i) -> new QuarantinedEntry(rs.getObject(1, UUID.class), rs.getLong(2), (Long) rs.getObject(3),
                        (Long) rs.getObject(4), (Long) rs.getObject(5), b64(rs.getBytes(6)),
                        rs.getBytes(7) == null ? null : b64(rs.getBytes(7)), (Boolean) rs.getObject(8)))
                .list();
        return new QuarantineState((long) q[0], (String) q[1], entries);
    }

    /** Device: the previous state was re-committed; what is still quarantined is now an orphan (erased later). */
    @Transactional
    public void restored(BackupPrincipal who, long n) {
        rls.bind(who.userId());
        String decision = jdbc.sql("SELECT quarantine_decision FROM backup_vault WHERE user_id = :user AND quarantine_n = :n")
                .param("user", who.userId()).param("n", n).query(String.class).optional().orElse(null);
        if (!"RESTORE".equals(decision)) {
            throw new ApiException(HttpStatus.CONFLICT, "RESTORE_NOT_ASKED", "Restoring this quarantine was not asked on the site.");
        }
        maintenance.confirmQuarantine(who.userId());
    }

    // ---------------------------------------------------------------- helpers

    private void requireMirror(UUID userId) {
        if (!jdbc.sql("SELECT EXISTS (SELECT 1 FROM backup_vault WHERE user_id = :user)").param("user", userId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NO_VAULT", "This account has no mirror.");
        }
    }

    private Confirmation find(UUID userId, UUID id) {
        return jdbc.sql("""
                SELECT id, kind, CASE WHEN status = 'PENDING' AND expires_at <= :now THEN 'EXPIRED' ELSE status END AS status, expires_at
                FROM backup_confirmation WHERE user_id = :user AND id = :id""")
                .param("user", userId).param("id", id).param("now", ts(clock.instant())).query(ConfirmationService::row).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CONFIRMATION_NOT_FOUND", "No such request."));
    }

    private static Confirmation row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Confirmation(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("status"),
                rs.getTimestamp("expires_at").toInstant());
    }

    private void event(UUID userId, String kind, UUID grantId, Instant now) {
        jdbc.sql("INSERT INTO backup_event (user_id, kind, grant_id, created_at) VALUES (:user, :kind, :grant, :now)")
                .param("user", userId).param("kind", kind).param("grant", grantId).param("now", ts(now)).update();
    }

    private String write(CreateVaultRequest req) {
        return json.writeValueAsString(req);
    }

    private CreateVaultRequest read(String payload) {
        return json.readValue(payload, CreateVaultRequest.class);
    }
}
