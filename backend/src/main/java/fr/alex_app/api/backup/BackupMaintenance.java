package fr.alex_app.api.backup;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import fr.alex_app.api.backup.storage.S3ObjectStorage;

/**
 * Upkeep of the backup (plugin's BACKUP-SPEC.md §6, §7.6, §10), across accounts but always one account per
 * transaction (Row Level Security bound to it):
 * <ul>
 * <li><b>erasing</b> (every 10 minutes): objects no file uses, past their 30-day grace period, are erased from S3
 * with the erasing credentials, marked DELETED, and leave the quota;</li>
 * <li><b>daily</b>: deletion marks older than 180 days purged; objects confirmed but never committed, after a day,
 * become orphans; reconciliation with the bucket: objects S3 holds but
 * the database does not know, older than 7 days (an upload never confirmed, or a database restore nobody claimed),
 * erased; objects the database expects but S3 lacks, reported; stored bytes recomputed.</li>
 * </ul>
 * The log carries counts, never an account or a file.
 */
@Component
public class BackupMaintenance {

    private static final Logger log = LoggerFactory.getLogger(BackupMaintenance.class);
    static final Duration TOMBSTONES = Duration.ofDays(180);
    static final Duration UNKNOWN_OBJECTS = Duration.ofDays(7);

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final S3ObjectStorage storage;
    private final TransactionTemplate tx;
    private final Clock clock;

    static final java.time.ZoneId PARIS = java.time.ZoneId.of("Europe/Paris");

    private final BackupAlerts alerts;

    public BackupMaintenance(JdbcClient jdbc, BackupRls rls, S3ObjectStorage storage, TransactionTemplate tx, Clock clock, BackupAlerts alerts) {
        this.alerts = alerts;
        this.jdbc = jdbc;
        this.rls = rls;
        this.storage = storage;
        this.tx = tx;
        this.clock = clock;
    }

    /** An object became an orphan: erased at `due` unless a file uses it again. */
    static void queueErasure(JdbcClient jdbc, UUID userId, byte[] objectId, Instant due) {
        jdbc.sql("INSERT INTO backup_gc (user_id, object_id, due_at) VALUES (:user, :id, :due) ON CONFLICT DO NOTHING")
                .param("user", userId).param("id", objectId).param("due", ts(due)).update();
    }

    private record Due(UUID userId, byte[] objectId) {
    }

    @Scheduled(fixedDelay = 10, timeUnit = TimeUnit.MINUTES)
    public void erase() {
        if (!storage.available()) {
            return;
        }
        List<Due> due = jdbc.sql("SELECT user_id, object_id FROM backup_gc WHERE due_at <= :now ORDER BY due_at LIMIT 500")
                .param("now", ts(clock.instant())).query((rs, n) -> new Due(rs.getObject("user_id", UUID.class), rs.getBytes("object_id")))
                .list();
        int erased = 0;
        for (Due d : due) {
            Boolean ok = tx.execute(s -> eraseOne(d));
            erased += Boolean.TRUE.equals(ok) ? 1 : 0;
        }
        if (erased > 0) {
            log.info("backup erasing: {} object(s) erased", erased);
        }
    }

    private boolean eraseOne(Due d) {
        rls.bind(d.userId());
        jdbc.sql("DELETE FROM backup_gc WHERE user_id = :user AND object_id = :id").param("user", d.userId()).param("id", d.objectId()).update();
        var row = jdbc.sql("""
                SELECT o.encrypted_size, v.storage_prefix FROM backup_object o JOIN backup_vault v ON v.user_id = o.user_id
                WHERE o.user_id = :user AND o.object_id = :id AND o.status = 'ORPHAN' FOR UPDATE OF o""")
                .param("user", d.userId()).param("id", d.objectId())
                .query((rs, n) -> new Object[] {rs.getLong(1), rs.getString(2)}).optional().orElse(null);
        if (row == null) {
            return false; // used again, quarantined, or gone with the mirror
        }
        storage.deleteObject((String) row[1], d.objectId());
        jdbc.sql("UPDATE backup_object SET status = 'DELETED', orphan_since = NULL WHERE user_id = :user AND object_id = :id")
                .param("user", d.userId()).param("id", d.objectId()).update();
        jdbc.sql("UPDATE backup_usage SET stored_bytes = GREATEST(stored_bytes - :n, 0) WHERE user_id = :user")
                .param("n", (long) row[0]).param("user", d.userId()).update();
        return true;
    }

    /** Daily, at 4:00 (Paris time): purge and reconciliation, one account at a time. */
    @Scheduled(cron = "0 0 4 * * *", zone = "Europe/Paris")
    public void daily() {
        // every account (the mirrors are behind Row Level Security): upkeep() returns at once without a mirror
        List<UUID> users = jdbc.sql("SELECT id FROM app_user").query(UUID.class).list();
        int[] totals = new int[3];
        for (UUID u : users) {
            int[] r = tx.execute(s -> upkeep(u));
            for (int i = 0; i < 3 && r != null; i++) {
                totals[i] += r[i];
            }
        }
        log.info("backup daily: {} mark(s) purged, {} unknown object(s) erased, {} expected object(s) missing", totals[0], totals[1], totals[2]);
    }

    /** One account: purge of old deletion marks, reconciliation with the bucket. Returns purged, erased, missing. */
    int[] upkeep(UUID userId) {
        rls.bind(userId);
        String prefix = jdbc.sql("SELECT storage_prefix FROM backup_vault WHERE user_id = :user").param("user", userId)
                .query(String.class).optional().orElse(null);
        if (prefix == null) {
            return new int[3];
        }
        Instant now = clock.instant();
        int purged = jdbc.sql("DELETE FROM backup_file WHERE user_id = :user AND deleted AND updated_at < :cutoff")
                .param("user", userId).param("cutoff", ts(now.minus(TOMBSTONES))).update();
        // the account page: a point per day of the space used, devices without reception for 30 days, quota level
        jdbc.sql("""
                INSERT INTO backup_usage_daily (user_id, day, stored_bytes)
                SELECT user_id, :day, stored_bytes FROM backup_usage WHERE user_id = :user
                ON CONFLICT (user_id, day) DO UPDATE SET stored_bytes = EXCLUDED.stored_bytes""")
                .param("user", userId).param("day", LocalDate.ofInstant(now, PARIS)).update();
        alerts.lateDevices(userId, now);
        long quota = jdbc.sql("SELECT backup_quota_bytes FROM app_user WHERE id = :user").param("user", userId).query(Long.class).single();
        long stored = jdbc.sql("SELECT coalesce(max(stored_bytes), 0) FROM backup_usage WHERE user_id = :user").param("user", userId)
                .query(Long.class).single();
        alerts.quota(userId, BackupAlerts.level(stored, quota, false), true);
        // an object uploaded and confirmed but never committed (the commit was refused, HEAD_MOVED, and retried with
        // a new object; or the device stopped): no file uses it, now or as a previous state, after a day
        jdbc.sql("""
                UPDATE backup_object o SET status = 'ORPHAN', orphan_since = :now
                WHERE o.user_id = :user AND o.status = 'AVAILABLE' AND o.created_at < :cutoff
                AND NOT EXISTS (SELECT 1 FROM backup_file f WHERE f.user_id = o.user_id
                    AND (f.object_id = o.object_id OR f.prev_object_id = o.object_id))
                RETURNING o.object_id""")
                .param("now", ts(now)).param("user", userId).param("cutoff", ts(now.minus(Duration.ofDays(1))))
                .query((rs, n) -> rs.getBytes(1)).list()
                .forEach(id -> queueErasure(jdbc, userId, id, now.plus(Duration.ofDays(1))));
        // re-encryption after a rotation done: no object left under an older epoch
        jdbc.sql("""
                UPDATE backup_vault v SET reencrypt_before = NULL WHERE v.user_id = :user AND v.reencrypt_before IS NOT NULL
                AND NOT EXISTS (SELECT 1 FROM backup_object o WHERE o.user_id = v.user_id AND o.epoch < v.epoch AND o.status = 'AVAILABLE')""")
                .param("user", userId).update();
        if (!storage.available()) {
            return new int[] {purged, 0, 0};
        }
        Set<String> known = new HashSet<>(jdbc.sql("SELECT object_id FROM backup_object WHERE user_id = :user AND status <> 'DELETED'")
                .param("user", userId).query((rs, n) -> HexFormat.of().formatHex(rs.getBytes(1))).list());
        Set<String> inS3 = new HashSet<>();
        int erased = 0;
        for (S3ObjectStorage.Listed o : storage.list(prefix)) {
            if (o.objectId() == null) {
                continue;
            }
            String hex = HexFormat.of().formatHex(o.objectId());
            inS3.add(hex);
            if (!known.contains(hex) && o.lastModified().isBefore(now.minus(UNKNOWN_OBJECTS))) {
                storage.deleteObject(prefix, o.objectId());
                erased++;
            }
        }
        int missing = (int) jdbc.sql("SELECT object_id FROM backup_object WHERE user_id = :user AND status IN ('AVAILABLE', 'ORPHAN', 'QUARANTINED')")
                .param("user", userId).query((rs, n) -> HexFormat.of().formatHex(rs.getBytes(1))).list().stream()
                .filter(h -> !inS3.contains(h)).count();
        jdbc.sql("""
                UPDATE backup_usage SET stored_bytes = (SELECT COALESCE(SUM(encrypted_size), 0) FROM backup_object
                    WHERE user_id = :user AND status IN ('AVAILABLE', 'ORPHAN', 'QUARANTINED')) WHERE user_id = :user""")
                .param("user", userId).update();
        return new int[] {purged, erased, missing};
    }

    // ---------------------------------------------------------------- quarantine decisions (site, session)

    /** The lawyer confirms the destruction: the quarantined contents become orphans (erased after the grace period). */
    public void confirmQuarantine(UUID userId) {
        rls.bind(userId);
        Instant now = clock.instant();
        List<byte[]> ids = jdbc.sql("UPDATE backup_object SET status = 'ORPHAN', orphan_since = :now WHERE user_id = :user AND status = 'QUARANTINED' RETURNING object_id")
                .param("now", ts(now)).param("user", userId).query((rs, n) -> rs.getBytes(1)).list();
        ids.forEach(id -> queueErasure(jdbc, userId, id, now.plus(CommitService.GRACE)));
        jdbc.sql("UPDATE backup_vault SET quarantine_n = NULL, quarantine_decision = NULL WHERE user_id = :user").param("user", userId).update();
    }

    /** The lawyer asks to restore the previous state: the next device online re-commits it (GET /quarantine). */
    public void requestRestore(UUID userId) {
        rls.bind(userId);
        jdbc.sql("UPDATE backup_vault SET quarantine_decision = 'RESTORE' WHERE user_id = :user AND quarantine_n IS NOT NULL")
                .param("user", userId).update();
    }
}
