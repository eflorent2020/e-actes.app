package fr.alex_app.api.backup;

import fr.alex_app.api.mail.Outbox;
import static fr.alex_app.api.backup.BackupDtos.b64;
import static fr.alex_app.api.backup.BackupDtos.bytes;
import static fr.alex_app.api.backup.BackupDtos.uuidBytes;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.backup.BackupDtos.ChangeCommit;
import fr.alex_app.api.backup.BackupDtos.ChangeEntry;
import fr.alex_app.api.backup.BackupDtos.Changes;
import fr.alex_app.api.backup.BackupDtos.CommitEntry;
import fr.alex_app.api.backup.BackupDtos.CommitRequest;
import fr.alex_app.api.backup.BackupDtos.CommitResponse;
import fr.alex_app.api.backup.BackupDtos.Conflict;
import fr.alex_app.api.backup.BackupDtos.Written;
import fr.alex_app.api.backup.auth.BackupPrincipal;
import fr.alex_app.api.backup.crypto.CommitBody;
import fr.alex_app.api.common.ApiException;

/**
 * The only write of the files' state (BACKUP-SPEC.md §5, BACKUP-CRYPTO.md §7): an atomic batch chained on the head
 * the device knows (optimistic lock on the head, then on each entry's revision), whose canonical body must cite
 * exactly the entries sent (the server cannot check the token: it has no key). Objects a file no longer uses become
 * orphans, erased after the grace period. And the journal read back by the other devices (GET /changes), by whole
 * commits.
 */
@Service
public class CommitService {

    static final int MAX_WITH_CONTENT = 500;
    static final Duration GRACE = Duration.ofDays(30);
    private static final int MAX_META = 16 * 1024;

    private record Current(long revision, byte[] meta, byte[] objectId, boolean deleted, long commitN) {
    }

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final Clock clock;

    private final BackupAlerts alerts;

    public CommitService(JdbcClient jdbc, BackupRls rls, Clock clock, BackupAlerts alerts) {
        this.alerts = alerts;
        this.jdbc = jdbc;
        this.rls = rls;
        this.clock = clock;
    }

    @Transactional
    public CommitResponse commit(BackupPrincipal who, String vaultHeader, String epochHeader, CommitRequest req) {
        rls.bind(who.userId());
        Mirror m = Mirror.lock(jdbc, who);
        m.checkWrite(vaultHeader, epochHeader);
        byte[] prevToken = req.prevToken() == null || req.prevToken().isEmpty() ? new byte[0] : bytes("prevToken", req.prevToken(), 32);
        byte[] headToken = m.headToken() == null ? new byte[0] : m.headToken();
        if (req.n() != m.headN() + 1 || !Arrays.equals(prevToken, headToken)) {
            throw new ApiException(HttpStatus.CONFLICT, "HEAD_MOVED",
                    "Another device wrote first: receive its commits, then retry on the new head (" + m.headN() + ").");
        }
        byte[] token = bytes("token", req.token(), 32);
        if (token.length != 32) {
            throw ApiException.validation("token", "BAD_LENGTH", "token must be 32 bytes.");
        }
        checkShape(req.entries());

        List<Current> current = new ArrayList<>();
        List<Conflict> conflicts = new ArrayList<>();
        for (CommitEntry e : req.entries()) {
            Current c = lockFile(who, e.fileId());
            current.add(c);
            if ((c == null ? 0 : c.revision()) != e.baseRevision()) {
                conflicts.add(c == null ? new Conflict(e.fileId(), 0, null, null, false)
                        : new Conflict(e.fileId(), c.revision(), b64(c.meta()), b64(c.objectId()), c.deleted()));
            }
        }
        if (!conflicts.isEmpty()) {
            throw new RevisionConflict(conflicts);
        }

        List<CommitBody.Entry> cited = new ArrayList<>();
        List<byte[]> metas = new ArrayList<>();
        List<byte[]> objects = new ArrayList<>();
        for (CommitEntry e : req.entries()) {
            byte[] meta = bytes("meta", e.meta(), MAX_META);
            byte[] objectId = e.objectId() == null ? null : ObjectService.objectId("objectId", e.objectId());
            if (objectId != null && !available(who, objectId)) {
                throw new ApiException(HttpStatus.CONFLICT, "OBJECT_NOT_AVAILABLE",
                        "A file points to an object that is not uploaded and confirmed.");
            }
            metas.add(meta);
            objects.add(objectId);
            cited.add(new CommitBody.Entry(uuidBytes(e.fileId()), e.baseRevision() + 1, e.deleted(), objectId, CommitBody.sha256(meta)));
        }
        byte[] body = bytes("body", req.body(), 8 * 1024 * 1024);
        boolean matches;
        try {
            matches = CommitBody.matches(body, uuidBytes(m.vaultId()), m.epoch(), req.n(), prevToken, uuidBytes(who.grantId()), cited);
        } catch (IllegalArgumentException ex) {
            matches = false;
        }
        if (!matches) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BODY_MISMATCH",
                    "The commit body does not cite exactly the entries sent.");
        }

        Instant now = clock.instant();
        int destroyed = destroyedBy(req.entries(), current);
        boolean massive = Quarantine.applies(destroyed, recentlyDestroyed(who, now), liveFiles(who));
        // while a quarantine waits for the lawyer, what any commit replaces is kept too
        boolean pending = quarantinePending(who);
        boolean quarantine = massive || pending;
        long seq = m.seq();
        List<Written> written = new ArrayList<>();
        for (int i = 0; i < req.entries().size(); i++) {
            CommitEntry e = req.entries().get(i);
            seq++;
            write(who, e, current.get(i), metas.get(i), objects.get(i), req.n(), seq, now, quarantine, m.epoch());
            written.add(new Written(e.fileId(), e.baseRevision() + 1, seq));
        }
        jdbc.sql("""
                INSERT INTO backup_commit (user_id, n, epoch, prev_token, token, body, grant_id, last_seq, entry_count, created_at,
                    destroyed, quarantined)
                VALUES (:user, :n, :e, :prev, :token, :body, :grant, :last, :count, :now, :destroyed, :quarantined)""")
                .param("user", who.userId()).param("n", req.n()).param("e", m.epoch())
                .param("prev", prevToken.length == 0 ? null : prevToken).param("token", token).param("body", body)
                .param("grant", who.grantId()).param("last", seq).param("count", req.entries().size()).param("now", ts(now))
                .param("destroyed", destroyed).param("quarantined", quarantine).update();
        if (massive) {
            startQuarantine(who, req.n(), destroyed, now);
            if (!pending) {
                alerts.send(who.userId(), Outbox.Template.BACKUP_QUARANTINE, now);
            }
        }
        jdbc.sql("UPDATE backup_vault SET head_n = :n, head_token = :token, seq = :seq WHERE user_id = :user")
                .param("n", req.n()).param("token", token).param("seq", seq).param("user", who.userId()).update();
        jdbc.sql("""
                INSERT INTO backup_device (user_id, grant_id, last_push_at, client_version) VALUES (:user, :grant, :now, :v)
                ON CONFLICT (user_id, grant_id) DO UPDATE SET last_push_at = :now, client_version = :v""")
                .param("user", who.userId()).param("grant", who.grantId()).param("now", ts(now))
                .param("v", who.client().version()).update();
        return new CommitResponse(req.n(), b64(token), seq, written);
    }

    /** Limits of a batch (BACKUP-SPEC.md §9), one entry per file, a deletion has no object and the reverse. */
    private static void checkShape(List<CommitEntry> entries) {
        HashSet<UUID> files = new HashSet<>();
        int withContent = 0;
        for (CommitEntry e : entries) {
            if (!files.add(e.fileId())) {
                throw ApiException.validation("entries", "DUPLICATE", "A file appears twice in one commit.");
            }
            if (e.deleted() == (e.objectId() != null) || e.baseRevision() < 0) {
                throw ApiException.validation("entries", "BAD_ENTRY",
                        "A deleted entry has no object, a present one has one; revisions are not negative.");
            }
            if (e.deleted() && e.baseRevision() == 0) {
                throw ApiException.validation("entries", "BAD_ENTRY", "A file that was never sent cannot be deleted.");
            }
            withContent += e.objectId() == null ? 0 : 1;
        }
        if (withContent > MAX_WITH_CONTENT) {
            throw ApiException.validation("entries", "TOO_MANY", "At most " + MAX_WITH_CONTENT + " new contents per commit.");
        }
    }

    private Current lockFile(BackupPrincipal who, UUID fileId) {
        return jdbc.sql("SELECT revision, meta_ciphertext, object_id, deleted, commit_n FROM backup_file WHERE user_id = :user AND file_id = :f FOR UPDATE")
                .param("user", who.userId()).param("f", fileId)
                .query((rs, n) -> new Current(rs.getLong("revision"), rs.getBytes("meta_ciphertext"), rs.getBytes("object_id"),
                        rs.getBoolean("deleted"), rs.getLong("commit_n")))
                .optional().orElse(null);
    }

    private boolean available(BackupPrincipal who, byte[] objectId) {
        // an orphan or quarantined object (still in S3) can be used again: restoring after a quarantine, undoing a deletion
        boolean usable = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM backup_object WHERE user_id = :user AND object_id = :id
                    AND status IN ('AVAILABLE', 'ORPHAN', 'QUARANTINED'))""")
                .param("user", who.userId()).param("id", objectId).query(Boolean.class).single();
        if (usable) {
            jdbc.sql("""
                    UPDATE backup_object SET status = 'AVAILABLE', orphan_since = NULL
                    WHERE user_id = :user AND object_id = :id AND status IN ('ORPHAN', 'QUARANTINED')""")
                    .param("user", who.userId()).param("id", objectId).update();
            jdbc.sql("DELETE FROM backup_gc WHERE user_id = :user AND object_id = :id").param("user", who.userId()).param("id", objectId).update();
        }
        return usable;
    }

    private void write(BackupPrincipal who, CommitEntry e, Current old, byte[] meta, byte[] objectId, long n, long seq, Instant now,
            boolean quarantine, long epoch) {
        jdbc.sql("""
                INSERT INTO backup_file (user_id, file_id, revision, seq, meta_ciphertext, object_id, deleted, commit_n,
                    prev_meta_ciphertext, prev_object_id, prev_until, prev_revision, prev_commit_n, prev_epoch, prev_deleted,
                    updated_by, updated_at)
                VALUES (:user, :f, :rev, :seq, :meta, :obj, :deleted, :n, :pmeta, :pobj, :puntil, :prev, :pn, :pe, :pdel, :grant, :now)
                ON CONFLICT (user_id, file_id) DO UPDATE SET revision = :rev, seq = :seq, meta_ciphertext = :meta,
                    object_id = :obj, deleted = :deleted, commit_n = :n, prev_meta_ciphertext = :pmeta,
                    prev_object_id = :pobj, prev_until = :puntil, prev_revision = :prev, prev_commit_n = :pn,
                    prev_epoch = :pe, prev_deleted = :pdel, updated_by = :grant, updated_at = :now""")
                .params(Map.of("user", who.userId(), "f", e.fileId(), "rev", e.baseRevision() + 1, "seq", seq, "meta", meta,
                        "deleted", e.deleted(), "n", n, "grant", who.grantId(), "now", ts(now)))
                .param("obj", objectId).param("pmeta", old == null ? null : old.meta())
                .param("pobj", old == null ? null : old.objectId()).param("puntil", old == null ? null : ts(now.plus(GRACE)))
                .param("prev", old == null ? null : old.revision()).param("pn", old == null ? null : old.commitN())
                .param("pe", old == null ? null : epochOf(who, old.commitN(), epoch)).param("pdel", old == null ? null : old.deleted())
                .update();
        if (old != null && old.objectId() != null && !Arrays.equals(old.objectId(), objectId)) {
            orphanIfUnused(who, old.objectId(), now, quarantine);
        }
    }

    /** An object no file uses any more is kept for the grace period, then erased (and leaves the quota then). */
    private void orphanIfUnused(BackupPrincipal who, byte[] objectId, Instant now, boolean quarantine) {
        int orphaned = jdbc.sql("""
                UPDATE backup_object SET status = :status, orphan_since = :now
                WHERE user_id = :user AND object_id = :id AND status = 'AVAILABLE'
                AND NOT EXISTS (SELECT 1 FROM backup_file WHERE user_id = :user AND object_id = :id)""")
                .param("status", quarantine ? "QUARANTINED" : "ORPHAN").param("now", ts(now)).param("user", who.userId())
                .param("id", objectId).update();
        if (orphaned > 0 && !quarantine) {
            BackupMaintenance.queueErasure(jdbc, who.userId(), objectId, now.plus(GRACE));
        }
    }

    // ---------------------------------------------------------------- quarantine (BACKUP-SPEC.md §7.6)

    /** Entries of this batch that delete a file or replace its content. */
    private static int destroyedBy(List<CommitEntry> entries, List<Current> current) {
        int n = 0;
        for (int i = 0; i < entries.size(); i++) {
            Current c = current.get(i);
            CommitEntry e = entries.get(i);
            boolean replaced = c != null && !c.deleted() && (e.deleted() || !e.objectId().equals(BackupDtos.b64(c.objectId())));
            n += replaced ? 1 : 0;
        }
        return n;
    }

    private int recentlyDestroyed(BackupPrincipal who, Instant now) {
        return jdbc.sql("SELECT COALESCE(SUM(destroyed), 0) FROM backup_commit WHERE user_id = :user AND created_at > :since")
                .param("user", who.userId()).param("since", ts(now.minus(Duration.ofHours(1)))).query(Integer.class).single();
    }

    private int liveFiles(BackupPrincipal who) {
        return jdbc.sql("SELECT count(*) FROM backup_file WHERE user_id = :user AND NOT deleted").param("user", who.userId())
                .query(Integer.class).single();
    }

    private boolean quarantinePending(BackupPrincipal who) {
        return jdbc.sql("SELECT quarantine_n IS NOT NULL FROM backup_vault WHERE user_id = :user").param("user", who.userId())
                .query(Boolean.class).single();
    }

    private long epochOf(BackupPrincipal who, long commitN, long fallback) {
        return jdbc.sql("SELECT epoch FROM backup_commit WHERE user_id = :user AND n = :n").param("user", who.userId())
                .param("n", commitN).query(Long.class).optional().orElse(fallback);
    }

    /** A mass destruction: accepted, its replaced contents kept (QUARANTINED), the lawyer alerted. */
    private void startQuarantine(BackupPrincipal who, long n, int destroyed, Instant now) {
        jdbc.sql("""
                UPDATE backup_vault SET quarantine_n = COALESCE(quarantine_n, :n), quarantine_decision = COALESCE(quarantine_decision, 'PENDING')
                WHERE user_id = :user""").param("n", n).param("user", who.userId()).update();
        jdbc.sql("""
                INSERT INTO backup_event (user_id, kind, grant_id, detail, created_at)
                VALUES (:user, 'QUARANTINE', :grant, CAST(:detail AS jsonb), :now)""")
                .param("user", who.userId()).param("grant", who.grantId()).param("detail", "{\"commit\":" + n + ",\"files\":" + destroyed + "}")
                .param("now", ts(now)).update();
    }

    // ---------------------------------------------------------------- GET /changes

    /**
     * Entries changed after {@code since}, with the commits that wrote them, page by page; a page holds whole commits
     * (at least one), up to about {@code limit} entries.
     */
    @Transactional
    public Changes changes(BackupPrincipal who, long since, int limit) {
        rls.bind(who.userId());
        var v = jdbc.sql("SELECT head_n, head_token, format_version FROM backup_vault WHERE user_id = :user")
                .param("user", who.userId())
                .query((rs, n) -> new Object[] {rs.getLong("head_n"), rs.getBytes("head_token"), rs.getInt("format_version")})
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_VAULT", "This account has no mirror yet."));
        if ((int) v[2] > who.client().maxFormat()) {
            throw new ApiException(HttpStatus.CONFLICT, "FORMAT_UNSUPPORTED",
                    "Another device writes a newer format: update the e-actes plugin on this device.");
        }
        List<ChangeCommit> commits = new ArrayList<>();
        long pageEnd = since;
        int count = 0;
        boolean more = false;
        for (var c : jdbc.sql("""
                SELECT n, epoch, prev_token, token, body, grant_id, last_seq, entry_count FROM backup_commit
                WHERE user_id = :user AND last_seq > :since ORDER BY n LIMIT :max""")
                .param("user", who.userId()).param("since", since).param("max", limit + 1)
                .query((rs, n) -> new Object[] {new ChangeCommit(rs.getLong("n"), rs.getLong("epoch"), b64(rs.getBytes("prev_token")),
                        b64(rs.getBytes("token")), b64(rs.getBytes("body")), rs.getObject("grant_id", UUID.class)),
                        rs.getLong("last_seq"), rs.getInt("entry_count")})
                .list()) {
            if (!commits.isEmpty() && count + (int) c[2] > limit) {
                more = true;
                break;
            }
            commits.add((ChangeCommit) c[0]);
            pageEnd = (long) c[1];
            count += (int) c[2];
        }
        List<ChangeEntry> entries = jdbc.sql("""
                SELECT f.file_id, f.revision, f.commit_n, f.seq, f.meta_ciphertext, f.object_id, f.deleted, o.encrypted_size
                FROM backup_file f LEFT JOIN backup_object o ON o.user_id = f.user_id AND o.object_id = f.object_id
                WHERE f.user_id = :user AND f.seq > :since AND f.seq <= :end ORDER BY f.seq""")
                .param("user", who.userId()).param("since", since).param("end", pageEnd)
                .query((rs, n) -> new ChangeEntry(rs.getObject("file_id", UUID.class), rs.getLong("revision"),
                        rs.getLong("commit_n"), rs.getLong("seq"), b64(rs.getBytes("meta_ciphertext")),
                        b64(rs.getBytes("object_id")), rs.getBoolean("deleted"), (Long) rs.getObject("encrypted_size")))
                .list();
        jdbc.sql("UPDATE backup_device SET last_pull_at = :now, last_pull_seq = :seq WHERE user_id = :user AND grant_id = :grant")
                .param("now", ts(clock.instant())).param("seq", pageEnd).param("user", who.userId()).param("grant", who.grantId())
                .update();
        return new Changes(entries, commits, pageEnd, more, (long) v[0], b64((byte[]) v[1]));
    }

    /** 409 REVISION_CONFLICT carrying the current state of every entry in conflict. */
    public static final class RevisionConflict extends RuntimeException {
        private final transient List<Conflict> conflicts;

        RevisionConflict(List<Conflict> conflicts) {
            super("REVISION_CONFLICT");
            this.conflicts = List.copyOf(conflicts);
        }

        public List<Conflict> conflicts() {
            return conflicts;
        }
    }
}
