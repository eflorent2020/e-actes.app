package fr.alex_app.api.backup;

import static fr.alex_app.api.backup.BackupDtos.bytes;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.Optional;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.backup.BackupDtos.DownloadRequest;
import fr.alex_app.api.backup.BackupDtos.DownloadResponse;
import fr.alex_app.api.backup.BackupDtos.DownloadUrl;
import fr.alex_app.api.backup.BackupDtos.ObjectAnnounce;
import fr.alex_app.api.backup.BackupDtos.PrepareRequest;
import fr.alex_app.api.backup.BackupDtos.PrepareResponse;
import fr.alex_app.api.backup.BackupDtos.UploadUrl;
import fr.alex_app.api.backup.BackupDtos.Usage;
import fr.alex_app.api.backup.auth.BackupPrincipal;
import fr.alex_app.api.backup.storage.S3ObjectStorage;
import fr.alex_app.api.common.ApiException;

/**
 * Encrypted objects (BACKUP-SPEC.md §5 and §6): announced with their size and SHA-256 (quota reserved under the
 * account's usage lock), uploaded by the device straight to S3 with a presigned URL bound to both, then confirmed
 * once S3 holds exactly that (PENDING → AVAILABLE, reservation → storage). Reservations not confirmed within an hour
 * are released at the account's next announcement (no cross-account job: Row Level Security keeps each transaction to
 * one account).
 */
@Service
public class ObjectService {

    /** 200 MiB file, plus the codec byte and the object's header, nonce and tag. */
    static final long MAX_OBJECT = 200L * 1024 * 1024 + 1024;
    static final Duration RESERVATION = Duration.ofHours(1);

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final S3ObjectStorage storage;
    private final Clock clock;

    private final BackupAlerts alerts;

    /** S3 checks of a batch confirmation, in parallel (I/O bound). */
    private static final java.util.concurrent.ExecutorService HEADS = java.util.concurrent.Executors.newFixedThreadPool(8,
            Thread.ofVirtual().name("backup-head-", 0).factory());

    public ObjectService(JdbcClient jdbc, BackupRls rls, S3ObjectStorage storage, Clock clock, BackupAlerts alerts) {
        this.alerts = alerts;
        this.jdbc = jdbc;
        this.rls = rls;
        this.storage = storage;
        this.clock = clock;
    }

    private record Existing(long size, byte[] sha256, String status) {
    }

    @Transactional
    public PrepareResponse prepare(BackupPrincipal who, String vaultHeader, String epochHeader, PrepareRequest req) {
        rls.bind(who.userId());
        Mirror m = Mirror.lock(jdbc, who);
        m.checkWrite(vaultHeader, epochHeader);
        requireStorage();
        Instant now = clock.instant();
        lockUsage(who);
        releaseExpired(who, now);

        long quota = jdbc.sql("SELECT backup_quota_bytes FROM app_user WHERE id = :user").param("user", who.userId())
                .query(Long.class).single();
        Usage usage = usage(who, quota);
        List<UploadUrl> uploads = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        long reserved = 0;
        long adopted = 0;
        for (ObjectAnnounce a : req.objects()) {
            Outcome o = announce(who, m, a, now, seen);
            uploads.add(o.upload());
            reserved += o.reserved();
            adopted += o.adopted();
        }
        if (usage.storedBytes() + usage.reservedBytes() + reserved + adopted > quota) {
            alerts.quota(who.userId(), BackupAlerts.level(usage.storedBytes(), quota, true), false);
            throw new ApiException(HttpStatus.CONFLICT, "QUOTA_EXCEEDED",
                    "The backup space of the account is full: nothing more can be sent.");
        }
        jdbc.sql("""
                UPDATE backup_usage SET reserved_bytes = reserved_bytes + :r, stored_bytes = stored_bytes + :a,
                    updated_at = :now WHERE user_id = :user""")
                .param("r", reserved).param("a", adopted).param("now", ts(now)).param("user", who.userId()).update();
        return new PrepareResponse(uploads, usage(who, quota));
    }

    /** What one announcement did: an upload URL (or none, adopted), and the bytes reserved or stored at once. */
    private record Outcome(UploadUrl upload, long reserved, long adopted) {
    }

    /**
     * One announced object:
     * <ul>
     * <li>new identifier, nothing in S3: PENDING, quota reserved, presigned upload;</li>
     * <li>new to the database, announced as <code>known</code>, and already in S3 with exactly this size and SHA-256
     * (a device republishing after a database restore): <b>adopted</b>, AVAILABLE at once, no upload (BACKUP-SPEC.md
     * §5, §10.2);</li>
     * <li>same announcement still PENDING (upload resumed): a new URL, nothing reserved twice;</li>
     * <li>anything else reuses an identifier: refused.</li>
     * </ul>
     */
    private Outcome announce(BackupPrincipal who, Mirror m, ObjectAnnounce a, Instant now, Set<String> seen) {
        byte[] id = objectId("objectId", a.objectId());
        byte[] sha = sha256(a.sha256());
        if (!seen.add(HexFormat.of().formatHex(id))) {
            throw ApiException.validation("objects", "DUPLICATE", "An object is announced twice.");
        }
        if (a.encryptedSize() <= 0 || a.encryptedSize() > MAX_OBJECT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_TOO_LARGE", "An object exceeds the 200 MiB limit.");
        }
        long epoch = a.epoch() == null ? m.epoch() : a.epoch();
        Existing e = existing(who, id);
        if (e != null) {
            if (!"PENDING".equals(e.status()) || e.size() != a.encryptedSize() || !Arrays.equals(e.sha256(), sha)) {
                throw idTaken();
            }
            return new Outcome(presigned(m, a, id, sha), 0, 0);
        }
        // adoption only for an object the device says it may have sent before (republishing after a database
        // restore): a fresh random identifier cannot be in S3, and checking would cost one S3 request per object
        Optional<S3ObjectStorage.Head> inS3 = Boolean.TRUE.equals(a.known()) ? storage.head(m.storagePrefix(), id) : Optional.empty();
        if (inS3.isPresent()) {
            S3ObjectStorage.Head h = inS3.get();
            if (h.size() != a.encryptedSize() || h.sha256Base64() == null
                    || !h.sha256Base64().equals(Base64.getEncoder().encodeToString(sha)) || epoch > m.epoch()) {
                throw idTaken();
            }
            insert(who, id, epoch, a.encryptedSize(), sha, "AVAILABLE", now);
            return new Outcome(new UploadUrl(a.objectId(), null, null, null, true), 0, a.encryptedSize());
        }
        if (epoch != m.epoch()) {
            throw new ApiException(HttpStatus.CONFLICT, "EPOCH_CHANGED", "New objects are encrypted at epoch " + m.epoch() + ".");
        }
        insert(who, id, epoch, a.encryptedSize(), sha, "PENDING", now);
        return new Outcome(presigned(m, a, id, sha), a.encryptedSize(), 0);
    }

    private UploadUrl presigned(Mirror m, ObjectAnnounce a, byte[] id, byte[] sha) {
        S3ObjectStorage.Upload u = storage.presignPut(m.storagePrefix(), id, a.encryptedSize(), sha);
        return new UploadUrl(a.objectId(), u.url().toString(), u.headers(), u.expiresAt(), false);
    }

    private void insert(BackupPrincipal who, byte[] id, long epoch, long size, byte[] sha, String status, Instant now) {
        jdbc.sql("""
                INSERT INTO backup_object (user_id, object_id, epoch, encrypted_size, sha256, status, created_at)
                VALUES (:user, :id, :e, :size, :sha, :status, :now)""")
                .param("user", who.userId()).param("id", id).param("e", epoch).param("size", size).param("sha", sha)
                .param("status", status).param("now", ts(now)).update();
    }

    private static ApiException idTaken() {
        return new ApiException(HttpStatus.CONFLICT, "OBJECT_ID_TAKEN", "Object identifiers are random and new for every upload.");
    }

    /** Confirms an upload: S3 must hold exactly the announced size and SHA-256. Idempotent. */
    @Transactional
    public Usage complete(BackupPrincipal who, String objectIdHex) {
        rls.bind(who.userId());
        Mirror m = Mirror.lock(jdbc, who);
        requireStorage();
        byte[] id = hexId(objectIdHex);
        lockUsage(who);
        Existing e = existing(who, id);
        if (e == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_OBJECT", "This object was not announced.");
        }
        if ("PENDING".equals(e.status())) {
            S3ObjectStorage.Head head = storage.head(m.storagePrefix(), id).orElseThrow(() -> new ApiException(
                    HttpStatus.CONFLICT, "OBJECT_NOT_UPLOADED", "S3 does not hold this object (yet)."));
            String expected = Base64.getEncoder().encodeToString(e.sha256());
            if (head.size() != e.size() || (head.sha256Base64() != null && !head.sha256Base64().equals(expected))) {
                throw new ApiException(HttpStatus.CONFLICT, "OBJECT_MISMATCH", "S3 holds another size or content.");
            }
            jdbc.sql("UPDATE backup_object SET status = 'AVAILABLE' WHERE user_id = :user AND object_id = :id")
                    .param("user", who.userId()).param("id", id).update();
            jdbc.sql("""
                    UPDATE backup_usage SET reserved_bytes = GREATEST(reserved_bytes - :n, 0),
                        stored_bytes = stored_bytes + :n, updated_at = :now WHERE user_id = :user""")
                    .param("n", e.size()).param("now", ts(clock.instant())).param("user", who.userId()).update();
        }
        long quota = jdbc.sql("SELECT backup_quota_bytes FROM app_user WHERE id = :user").param("user", who.userId())
                .query(Long.class).single();
        Usage u = usage(who, quota);
        if ("PENDING".equals(e.status())) {
            uploaded(who, e.size());
            alerts.quota(who.userId(), BackupAlerts.level(u.storedBytes(), quota, false), false);
        }
        return u;
    }

    /**
     * Confirms many uploads at once (up to 500): one lock, the S3 checks in parallel. Same rules as {@link #complete}
     * for each object; all or nothing.
     */
    @Transactional
    public Usage completeAll(BackupPrincipal who, List<String> objectIds) {
        rls.bind(who.userId());
        Mirror m = Mirror.lock(jdbc, who);
        requireStorage();
        lockUsage(who);
        record Pending(byte[] id, Existing e) {
        }
        List<Pending> pending = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String value : objectIds) {
            byte[] id = objectId("objectIds", value);
            if (!seen.add(HexFormat.of().formatHex(id))) {
                throw ApiException.validation("objectIds", "DUPLICATE", "An object is confirmed twice.");
            }
            Existing e = existing(who, id);
            if (e == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_OBJECT", "An object was not announced.");
            }
            if ("PENDING".equals(e.status())) {
                pending.add(new Pending(id, e));
            }
        }
        List<CompletableFuture<Optional<S3ObjectStorage.Head>>> heads = pending.stream()
                .map(p -> CompletableFuture.supplyAsync(() -> storage.head(m.storagePrefix(), p.id()), HEADS)).toList();
        long bytes = 0;
        for (int i = 0; i < pending.size(); i++) {
            Pending p = pending.get(i);
            S3ObjectStorage.Head head = heads.get(i).join().orElseThrow(() -> new ApiException(HttpStatus.CONFLICT,
                    "OBJECT_NOT_UPLOADED", "S3 does not hold an object (yet)."));
            String expected = Base64.getEncoder().encodeToString(p.e().sha256());
            if (head.size() != p.e().size() || (head.sha256Base64() != null && !head.sha256Base64().equals(expected))) {
                throw new ApiException(HttpStatus.CONFLICT, "OBJECT_MISMATCH", "S3 holds another size or content.");
            }
            jdbc.sql("UPDATE backup_object SET status = 'AVAILABLE' WHERE user_id = :user AND object_id = :id")
                    .param("user", who.userId()).param("id", p.id()).update();
            bytes += p.e().size();
        }
        jdbc.sql("""
                UPDATE backup_usage SET reserved_bytes = GREATEST(reserved_bytes - :n, 0),
                    stored_bytes = stored_bytes + :n, updated_at = :now WHERE user_id = :user""")
                .param("n", bytes).param("now", ts(clock.instant())).param("user", who.userId()).update();
        long quota = jdbc.sql("SELECT backup_quota_bytes FROM app_user WHERE id = :user").param("user", who.userId())
                .query(Long.class).single();
        Usage u = usage(who, quota);
        if (bytes > 0) {
            uploaded(who, bytes);
            alerts.quota(who.userId(), BackupAlerts.level(u.storedBytes(), quota, false), false);
        }
        return u;
    }

    /** Volumes of the day (account page): uploaded on confirmation, downloaded when URLs are handed out. */
    private void uploaded(BackupPrincipal who, long bytes) {
        daily(who, bytes, 0);
    }

    private void daily(BackupPrincipal who, long up, long down) {
        jdbc.sql("""
                INSERT INTO backup_usage_daily (user_id, day, stored_bytes, uploaded_bytes, downloaded_bytes)
                VALUES (:user, :day, (SELECT stored_bytes FROM backup_usage WHERE user_id = :user), :up, :down)
                ON CONFLICT (user_id, day) DO UPDATE SET uploaded_bytes = backup_usage_daily.uploaded_bytes + :up,
                    downloaded_bytes = backup_usage_daily.downloaded_bytes + :down, stored_bytes = EXCLUDED.stored_bytes""")
                .param("user", who.userId()).param("day", java.time.LocalDate.ofInstant(clock.instant(), java.time.ZoneId.of("Europe/Paris")))
                .param("up", up).param("down", down).update();
    }

    /** Presigned GETs for objects of the account still in S3 (AVAILABLE, ORPHAN, QUARANTINED). */
    @Transactional
    public DownloadResponse download(BackupPrincipal who, DownloadRequest req) {
        rls.bind(who.userId());
        String prefix = jdbc.sql("SELECT storage_prefix FROM backup_vault WHERE user_id = :user")
                .param("user", who.userId()).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_VAULT", "This account has no mirror yet."));
        requireStorage();
        List<DownloadUrl> out = new ArrayList<>();
        for (String value : req.objectIds()) {
            byte[] id = objectId("objectIds", value);
            var row = jdbc.sql("""
                    SELECT encrypted_size, epoch FROM backup_object WHERE user_id = :user AND object_id = :id
                    AND status IN ('AVAILABLE', 'ORPHAN', 'QUARANTINED')""")
                    .param("user", who.userId()).param("id", id)
                    .query((rs, n) -> new long[] {rs.getLong("encrypted_size"), rs.getLong("epoch")}).optional()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OBJECT_NOT_AVAILABLE",
                            "An object is not available."));
            out.add(new DownloadUrl(value, storage.presignGet(prefix, id).toString(), row[0], row[1]));
        }
        daily(who, 0, out.stream().mapToLong(DownloadUrl::encryptedSize).sum());
        return new DownloadResponse(out);
    }

    // ---------------------------------------------------------------- helpers

    private void requireStorage() {
        if (!storage.available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_UNAVAILABLE", "Backup storage is not available.");
        }
    }

    private void lockUsage(BackupPrincipal who) {
        jdbc.sql("INSERT INTO backup_usage (user_id) VALUES (:user) ON CONFLICT (user_id) DO NOTHING")
                .param("user", who.userId()).update();
        jdbc.sql("SELECT 1 FROM backup_usage WHERE user_id = :user FOR UPDATE").param("user", who.userId())
                .query(Integer.class).single();
    }

    /** Announced more than an hour ago and never confirmed: the reservation goes back to the account. */
    private void releaseExpired(BackupPrincipal who, Instant now) {
        Long released = jdbc.sql("""
                WITH gone AS (
                    DELETE FROM backup_object WHERE user_id = :user AND status = 'PENDING' AND created_at < :cutoff
                    RETURNING encrypted_size)
                SELECT COALESCE(SUM(encrypted_size), 0) FROM gone""")
                .param("user", who.userId()).param("cutoff", ts(now.minus(RESERVATION))).query(Long.class).single();
        if (released > 0) {
            jdbc.sql("UPDATE backup_usage SET reserved_bytes = GREATEST(reserved_bytes - :n, 0) WHERE user_id = :user")
                    .param("n", released).param("user", who.userId()).update();
        }
    }

    private Existing existing(BackupPrincipal who, byte[] id) {
        return jdbc.sql("SELECT encrypted_size, sha256, status FROM backup_object WHERE user_id = :user AND object_id = :id")
                .param("user", who.userId()).param("id", id)
                .query((rs, n) -> new Existing(rs.getLong("encrypted_size"), rs.getBytes("sha256"), rs.getString("status")))
                .optional().orElse(null);
    }

    private Usage usage(BackupPrincipal who, long quota) {
        return jdbc.sql("SELECT stored_bytes, reserved_bytes FROM backup_usage WHERE user_id = :user")
                .param("user", who.userId())
                .query((rs, n) -> new Usage(quota, rs.getLong("stored_bytes"), rs.getLong("reserved_bytes")))
                .optional().orElse(new Usage(quota, 0, 0));
    }

    static byte[] objectId(String field, String value) {
        byte[] id = bytes(field, value, 16);
        if (id.length != 16) {
            throw ApiException.validation(field, "BAD_LENGTH", "Object identifiers are 16 bytes.");
        }
        return id;
    }

    private static byte[] sha256(String value) {
        byte[] b = bytes("sha256", value, 32);
        if (b.length != 32) {
            throw ApiException.validation("sha256", "BAD_LENGTH", "sha256 must be 32 bytes.");
        }
        return b;
    }

    static byte[] hexId(String hex) {
        try {
            byte[] id = HexFormat.of().parseHex(hex);
            if (id.length == 16) {
                return id;
            }
        } catch (IllegalArgumentException e) {
            // below
        }
        throw ApiException.validation("objectId", "BAD_OBJECT_ID", "Object identifiers are 32 hex digits.");
    }
}
