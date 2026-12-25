package fr.alex_app.api.backup;

import static fr.alex_app.api.common.Sql.ts;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The backup as the account page shows it (plugin's BACKUP-SPEC.md §6.1), from what the server knows: sizes, counts,
 * devices and their activity, the head each device verified (short fingerprint, comparable with the plugin's), the
 * space used day by day, the date of the most recent file (`lastFileAt`), the sensitive events. Never a file name, a path or a content. Account already bound.
 */
@Component
public class BackupOverview {

    static final java.time.Duration RESYNC = java.time.Duration.ofDays(180);

    public record VaultView(String displayLabel, Instant createdAt, long files, long storedBytes, long quotaBytes, long pendingBytes,
            Instant pendingUntil, Instant lastCommitAt, String lastCommitDevice, long epoch, boolean rotationRequired,
            long oldObjects, Instant reencryptBefore, String headPrint, Instant lastFileAt) {
    }

    public record DeviceView(UUID grantId, String name, String os, String diskEncryption, Instant lastPushAt, Instant lastPullAt,
            String headPrint, String state) {
    }

    public record UsagePoint(LocalDate day, long storedBytes, long uploadedBytes, long downloadedBytes) {
    }

    public record EventLine(String kind, Instant at, String device, String detail) {
    }

    public record PairingLine(String deviceName, Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    BackupOverview(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Short fingerprint of a head token: first 4 bytes of its SHA-256 in hex (the plugin shows the same). */
    static String print(byte[] token) {
        if (token == null || token.length == 0) {
            return null;
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token), 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** "ok", "late" after 30 days without reception, "resync" after 180 (BACKUP-SPEC.md §7.5). */
    static String state(Instant lastPull, Instant now) {
        if (lastPull == null || lastPull.isBefore(now.minus(RESYNC))) {
            return lastPull == null ? "never" : "resync";
        }
        return lastPull.isBefore(now.minus(BackupAlerts.LATE)) ? "late" : "ok";
    }

    VaultView vault(UUID userId) {
        return jdbc.sql("""
                SELECT v.display_label, v.created_at, v.epoch, v.rotation_required, v.reencrypt_before, v.head_token,
                    (SELECT count(*) FROM backup_file f WHERE f.user_id = v.user_id AND NOT f.deleted) AS files,
                    coalesce((SELECT stored_bytes FROM backup_usage u WHERE u.user_id = v.user_id), 0) AS stored,
                    (SELECT backup_quota_bytes FROM app_user a WHERE a.id = v.user_id) AS quota,
                    (SELECT coalesce(sum(encrypted_size), 0) FROM backup_object o WHERE o.user_id = v.user_id
                        AND o.status IN ('ORPHAN', 'QUARANTINED')) AS pending,
                    (SELECT max(orphan_since) FROM backup_object o WHERE o.user_id = v.user_id AND o.status = 'ORPHAN') AS last_orphan,
                    (SELECT count(*) FROM backup_object o WHERE o.user_id = v.user_id AND o.epoch < v.epoch AND o.status = 'AVAILABLE') AS old,
                    (SELECT max(f.updated_at) FROM backup_file f WHERE f.user_id = v.user_id AND NOT f.deleted) AS last_file,
                    c.created_at AS commit_at, g.device_name AS commit_device
                FROM backup_vault v
                LEFT JOIN backup_commit c ON c.user_id = v.user_id AND c.n = v.head_n
                LEFT JOIN oauth_grant g ON g.id = c.grant_id
                WHERE v.user_id = :user""")
                .param("user", userId)
                .query((rs, n) -> new VaultView(rs.getString("display_label"), instant(rs, "created_at"), rs.getLong("files"),
                        rs.getLong("stored"), rs.getLong("quota"), rs.getLong("pending"),
                        instant(rs, "last_orphan") == null ? null : instant(rs, "last_orphan").plus(CommitService.GRACE),
                        instant(rs, "commit_at"), rs.getString("commit_device"), rs.getLong("epoch"), rs.getBoolean("rotation_required"),
                        rs.getLong("old"), instant(rs, "reencrypt_before"), print(rs.getBytes("head_token")), instant(rs, "last_file")))
                .optional().orElse(null);
    }

    List<DeviceView> devices(UUID userId) {
        Instant now = clock.instant();
        return jdbc.sql("""
                SELECT d.grant_id, g.device_name, d.os, d.disk_encryption, d.last_push_at, d.last_pull_at,
                    (SELECT c.token FROM backup_commit c WHERE c.user_id = d.user_id AND c.last_seq <= d.last_pull_seq
                        ORDER BY c.n DESC LIMIT 1) AS seen
                FROM backup_device d JOIN oauth_grant g ON g.id = d.grant_id
                WHERE d.user_id = :user AND g.revoked_at IS NULL AND g.expires_at > :now
                ORDER BY coalesce(d.last_pull_at, d.last_push_at) DESC NULLS LAST""")
                .param("user", userId).param("now", ts(now))
                .query((rs, n) -> new DeviceView(rs.getObject("grant_id", UUID.class), rs.getString("device_name"), rs.getString("os"),
                        rs.getString("disk_encryption"), instant(rs, "last_push_at"), instant(rs, "last_pull_at"),
                        print(rs.getBytes("seen")), state(instant(rs, "last_pull_at"), now)))
                .list();
    }

    List<UsagePoint> usage(UUID userId) {
        return jdbc.sql("""
                SELECT day, stored_bytes, uploaded_bytes, downloaded_bytes FROM backup_usage_daily
                WHERE user_id = :user AND day > :since ORDER BY day""")
                .param("user", userId).param("since", LocalDate.ofInstant(clock.instant(), BackupMaintenance.PARIS).minusDays(90))
                .query((rs, n) -> new UsagePoint(rs.getObject("day", LocalDate.class), rs.getLong(2), rs.getLong(3), rs.getLong(4)))
                .list();
    }

    List<EventLine> events(UUID userId) {
        return jdbc.sql("""
                SELECT e.kind, e.created_at, g.device_name, e.detail::text FROM backup_event e
                LEFT JOIN oauth_grant g ON g.id = e.grant_id
                WHERE e.user_id = :user ORDER BY e.created_at DESC, e.id DESC LIMIT 50""")
                .param("user", userId)
                .query((rs, n) -> new EventLine(rs.getString(1), instant(rs, "created_at"), rs.getString(3), rs.getString(4)))
                .list();
    }

    List<PairingLine> pairings(UUID userId) {
        return jdbc.sql("""
                SELECT g.device_name, p.created_at FROM backup_pairing p JOIN oauth_grant g ON g.id = p.grant_id
                WHERE p.user_id = :user AND p.status IN ('PENDING', 'ACCEPTED', 'CODE_SENT') AND p.expires_at > :now
                ORDER BY p.created_at""")
                .param("user", userId).param("now", ts(clock.instant()))
                .query((rs, n) -> new PairingLine(rs.getString(1), instant(rs, "created_at")))
                .list();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }
}
