package app.eactes.api.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.nimbusds.jose.util.JSONObjectUtils;

import app.eactes.api.backup.crypto.CommitBody;
import app.eactes.api.oauth.AccessTokenIssuer;
import app.eactes.api.oauth.GrantRepository;

/**
 * Phase 3, server side (plugin's BACKUP-PLAN.md): objects announced, uploaded to S3 and confirmed, files committed on
 * the chain's head with optimistic locks, the journal read back by whole commits, quota and every refusal. The
 * device's encryption is not needed here: the server only sees ciphertexts, so random bytes stand for them.
 */
class BackupUploadTests extends BackupS3Test {

    private static final Set<String> RESTRICTED = Set.of("host", "content-length");
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Autowired
    AccessTokenIssuer issuer;

    @Autowired
    GrantRepository grants;

    @Autowired
    TransactionTemplate tx;

    /** A device with its mirror: what it must send on every write, and its chain head. */
    final class Writer {
        final BackupDevice device;
        final UUID vaultId = UUID.randomUUID();
        long epoch = 0;
        long headN = 0;
        byte[] headToken = new byte[0];

        Writer(UUID user) throws Exception {
            device = new BackupDevice(issuer, grants, user, "USER", "BACKUP_BETA");
            byte[] recPub = BackupFixtures.randomPublicKey();
            mvc.perform(device.call(HttpMethod.PUT, "/backup/v1/vault").contentType(MediaType.APPLICATION_JSON).content("""
                    {"vaultId":"%s","recoveryPub":"%s","keyring":{"header":"%s","tag":"%s","envRec":"%s"},
                     "device":{"devicePub":"%s","envDev":"%s"}}""".formatted(vaultId, BackupFixtures.b64(recPub),
                    BackupFixtures.b64(BackupFixtures.keyringHeader(vaultId, 0, recPub, List.of(device))),
                    BackupFixtures.b64(BackupFixtures.random(32)), BackupFixtures.b64(BackupFixtures.random(141)),
                    BackupFixtures.b64(device.devicePub), BackupFixtures.b64(BackupFixtures.random(141)))))
                    .andExpect(status().isOk());
        }

        ResultActions post(String path, String json) throws Exception {
            return mvc.perform(device.call(HttpMethod.POST, path).header("X-Vault-Id", vaultId.toString())
                    .header("X-Vault-Epoch", Long.toString(epoch)).contentType(MediaType.APPLICATION_JSON).content(json));
        }

        ResultActions get(String path) throws Exception {
            return mvc.perform(device.call(HttpMethod.GET, path));
        }

        /** Announces, uploads and confirms one random ciphertext; returns its identifier. */
        byte[] upload(int size) throws Exception {
            byte[] id = BackupFixtures.random(16);
            byte[] blob = BackupFixtures.random(size);
            String prepared = post("/backup/v1/objects:prepare", announce(id, blob)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            Map<String, Object> upload = uploads(prepared).get(0);
            assertThat(put(upload, blob)).isEqualTo(200);
            post("/backup/v1/objects/" + HexFormat.of().formatHex(id) + ":complete", "").andExpect(status().isOk());
            return id;
        }

        /** Commits these entries on the current head; on success the head moves. */
        ResultActions commit(List<Entry> entries) throws Exception {
            long n = headN + 1;
            byte[] token = BackupFixtures.random(32);
            List<CommitBody.Entry> cited = entries.stream().map(e -> new CommitBody.Entry(BackupDtos.uuidBytes(e.fileId),
                    e.baseRevision + 1, e.objectId == null, e.objectId, sha256(e.meta))).toList();
            byte[] body = CommitBody.build(BackupDtos.uuidBytes(vaultId), epoch, n, headToken, BackupDtos.uuidBytes(device.grantId), cited);
            ResultActions r = post("/backup/v1/files:commit", commitJson(n, headToken, token, body, entries));
            if (r.andReturn().getResponse().getStatus() == 200) {
                headN = n;
                headToken = token;
            }
            return r;
        }
    }

    record Entry(UUID fileId, long baseRevision, byte[] meta, byte[] objectId) {
        static Entry of(UUID fileId, long base, byte[] objectId) {
            return new Entry(fileId, base, BackupFixtures.random(180), objectId);
        }
    }

    static String commitJson(long n, byte[] prev, byte[] token, byte[] body, List<Entry> entries) {
        List<String> items = new ArrayList<>();
        for (Entry e : entries) {
            items.add("""
                    {"fileId":"%s","baseRevision":%d,"meta":"%s","objectId":%s,"deleted":%s}""".formatted(e.fileId, e.baseRevision,
                    BackupFixtures.b64(e.meta), e.objectId == null ? "null" : "\"" + BackupFixtures.b64(e.objectId) + "\"",
                    e.objectId == null));
        }
        return """
                {"n":%d,"prevToken":%s,"token":"%s","body":"%s","entries":[%s]}""".formatted(n,
                prev.length == 0 ? "null" : "\"" + BackupFixtures.b64(prev) + "\"", BackupFixtures.b64(token),
                BackupFixtures.b64(body), String.join(",", items));
    }

    static String announce(byte[] id, byte[] blob) {
        return """
                {"objects":[{"objectId":"%s","encryptedSize":%d,"sha256":"%s"}]}""".formatted(BackupFixtures.b64(id), blob.length,
                BackupFixtures.b64(sha256(blob)));
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> uploads(String json) throws Exception {
        return (List<Map<String, Object>>) (List<?>) JSONObjectUtils.parse(json).get("uploads");
    }

    @SuppressWarnings("unchecked")
    static int put(Map<String, Object> upload, byte[] body) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(new java.net.URI((String) upload.get("url")))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body));
        ((Map<String, List<String>>) upload.get("headers")).forEach((name, values) -> {
            if (!RESTRICTED.contains(name.toLowerCase())) {
                values.forEach(v -> req.header(name, v));
            }
        });
        return HTTP.send(req.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private UUID betaAccount(long quota) throws Exception {
        String email = uniqueEmail();
        registeredUser(email, "USER", "BACKUP_BETA");
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        jdbc.update("UPDATE app_user SET backup_quota_bytes = ? WHERE id = ?", quota, user);
        return user;
    }

    private String objectStatus(UUID user, byte[] id) {
        return tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            return jdbc.queryForObject("SELECT status FROM backup_object WHERE object_id = ?", String.class, id);
        });
    }

    // ---------------------------------------------------------------- tests

    @Test
    void uploadCommitRenameModifyDeleteAndReadTheJournalBack() throws Exception {
        UUID user = betaAccount(10L << 20);
        Writer w = new Writer(user);
        byte[] o1 = w.upload(3000);
        byte[] o2 = w.upload(5000);
        w.get("/backup/v1/usage").andExpect(jsonPath("$.storedBytes").value(8000)).andExpect(jsonPath("$.reservedBytes").value(0));

        UUID f1 = UUID.randomUUID();
        UUID f2 = UUID.randomUUID();
        w.commit(List.of(Entry.of(f1, 0, o1), Entry.of(f2, 0, o2))).andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(1)).andExpect(jsonPath("$.seq").value(2))
                .andExpect(jsonPath("$.entries[0].revision").value(1));
        w.get("/backup/v1/head").andExpect(jsonPath("$.headN").value(1)).andExpect(jsonPath("$.seq").value(2))
                .andExpect(jsonPath("$.headToken").value(BackupFixtures.b64(w.headToken)));

        // rename: same object, new metadata; modify: new object, the old one becomes an orphan
        w.commit(List.of(Entry.of(f1, 1, o1))).andExpect(status().isOk()).andExpect(jsonPath("$.entries[0].revision").value(2));
        assertThat(objectStatus(user, o1)).isEqualTo("AVAILABLE");
        byte[] o3 = w.upload(4000);
        w.commit(List.of(Entry.of(f2, 1, o3))).andExpect(status().isOk());
        assertThat(objectStatus(user, o2)).isEqualTo("ORPHAN");
        // delete: a mark without object, the content becomes an orphan
        w.commit(List.of(Entry.of(f1, 2, null))).andExpect(status().isOk());
        assertThat(objectStatus(user, o1)).isEqualTo("ORPHAN");
        w.get("/backup/v1/usage").andExpect(jsonPath("$.storedBytes").value(12000));

        // the journal, by whole commits: page 1 = commit 1 (2 entries, both rewritten since: none left at seq ≤ 2)
        w.get("/backup/v1/changes?since=0&limit=1").andExpect(status().isOk())
                .andExpect(jsonPath("$.commits.length()").value(1)).andExpect(jsonPath("$.commits[0].n").value(1))
                .andExpect(jsonPath("$.commits[0].prevToken").doesNotExist()).andExpect(jsonPath("$.more").value(true))
                .andExpect(jsonPath("$.seq").value(2)).andExpect(jsonPath("$.headN").value(4));
        w.get("/backup/v1/changes?since=2").andExpect(status().isOk())
                .andExpect(jsonPath("$.commits.length()").value(3)).andExpect(jsonPath("$.more").value(false))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].fileId").value(f2.toString()))
                .andExpect(jsonPath("$.entries[0].encryptedSize").value(4000))
                .andExpect(jsonPath("$.entries[1].fileId").value(f1.toString()))
                .andExpect(jsonPath("$.entries[1].deleted").value(true))
                .andExpect(jsonPath("$.entries[1].revision").value(3));
        // downloads: the current object, and an orphan still in S3 during the grace period
        w.post("/backup/v1/objects:download", "{\"objectIds\":[\"%s\",\"%s\"]}".formatted(BackupFixtures.b64(o3), BackupFixtures.b64(o2)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.downloads[0].encryptedSize").value(4000));
    }

    @Test
    void writesAreRefusedOnAStaleHeadRevisionBodyObjectVaultOrEpoch() throws Exception {
        UUID user = betaAccount(10L << 20);
        Writer w = new Writer(user);
        byte[] o1 = w.upload(1000);
        UUID f1 = UUID.randomUUID();
        w.commit(List.of(Entry.of(f1, 0, o1))).andExpect(status().isOk());

        // stale head: another device committed first
        long n = w.headN;
        w.headN = 0;
        w.headToken = new byte[0];
        w.commit(List.of(Entry.of(UUID.randomUUID(), 0, o1))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HEAD_MOVED"));
        w.headN = n;
        w.headToken = tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            return jdbc.queryForObject("SELECT head_token FROM backup_vault", byte[].class);
        });
        // stale revision: the current state comes back for the merge
        w.commit(List.of(Entry.of(f1, 0, o1))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVISION_CONFLICT"))
                .andExpect(jsonPath("$.conflicts[0].fileId").value(f1.toString()))
                .andExpect(jsonPath("$.conflicts[0].revision").value(1))
                .andExpect(jsonPath("$.conflicts[0].objectId").value(BackupFixtures.b64(o1)));
        // an object announced but not confirmed
        byte[] pending = BackupFixtures.random(16);
        w.post("/backup/v1/objects:prepare", announce(pending, BackupFixtures.random(700))).andExpect(status().isOk());
        w.commit(List.of(Entry.of(UUID.randomUUID(), 0, pending))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OBJECT_NOT_AVAILABLE"));
        w.post("/backup/v1/objects/" + HexFormat.of().formatHex(pending) + ":complete", "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OBJECT_NOT_UPLOADED"));
        // a body that does not cite the entries sent
        byte[] body = CommitBody.build(BackupDtos.uuidBytes(w.vaultId), 0, w.headN + 1, w.headToken,
                BackupDtos.uuidBytes(w.device.grantId), List.of());
        w.post("/backup/v1/files:commit", commitJson(w.headN + 1, w.headToken, BackupFixtures.random(32), body,
                List.of(Entry.of(UUID.randomUUID(), 0, o1)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BODY_MISMATCH"));
        // a deletion of a file never sent, a duplicate entry
        w.commit(List.of(Entry.of(UUID.randomUUID(), 0, null))).andExpect(status().isBadRequest());
        Entry once = Entry.of(f1, 1, o1);
        byte[] single = CommitBody.build(BackupDtos.uuidBytes(w.vaultId), 0, w.headN + 1, w.headToken,
                BackupDtos.uuidBytes(w.device.grantId), List.of(new CommitBody.Entry(BackupDtos.uuidBytes(f1), 2, false, o1, sha256(once.meta()))));
        w.post("/backup/v1/files:commit", commitJson(w.headN + 1, w.headToken, BackupFixtures.random(32), single, List.of(once, once)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // another vault or another epoch
        mvc.perform(w.device.call(HttpMethod.POST, "/backup/v1/files:commit").header("X-Vault-Id", UUID.randomUUID().toString())
                .header("X-Vault-Epoch", "0").contentType(MediaType.APPLICATION_JSON).content("{\"n\":2,\"token\":\"AA\",\"body\":\"AA\",\"entries\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(w.device.call(HttpMethod.POST, "/backup/v1/objects:prepare").header("X-Vault-Id", UUID.randomUUID().toString())
                .header("X-Vault-Epoch", "0").contentType(MediaType.APPLICATION_JSON).content(announce(BackupFixtures.random(16), new byte[10])))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VAULT_MISMATCH"));
        w.epoch = 1;
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), new byte[10])).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EPOCH_CHANGED"));
        w.epoch = 0;
        // a rotation pending: every write waits for it
        tx.executeWithoutResult(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            jdbc.update("UPDATE backup_vault SET rotation_required = true");
        });
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), new byte[10])).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROTATION_REQUIRED"));
    }

    @Test
    void quotaReservationsResumeAndIdentifiers() throws Exception {
        UUID user = betaAccount(10_000);
        Writer w = new Writer(user);
        byte[] id = BackupFixtures.random(16);
        byte[] blob = BackupFixtures.random(6000);
        w.post("/backup/v1/objects:prepare", announce(id, blob)).andExpect(status().isOk())
                .andExpect(jsonPath("$.usage.reservedBytes").value(6000));
        // the same announcement again (resumed upload): no second reservation
        w.post("/backup/v1/objects:prepare", announce(id, blob)).andExpect(status().isOk())
                .andExpect(jsonPath("$.usage.reservedBytes").value(6000));
        // the same identifier for another content: refused
        w.post("/backup/v1/objects:prepare", announce(id, BackupFixtures.random(6000))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OBJECT_ID_TAKEN"));
        // 6000 reserved + 5000 > 10000
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(5000)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        // an upload bound to its checksum: another body is refused by S3, and complete sees nothing
        String prepared = w.post("/backup/v1/objects:prepare", announce(id, blob)).andReturn().getResponse().getContentAsString();
        assertThat(put(uploads(prepared).get(0), BackupFixtures.random(6000))).isBetween(400, 499);
        w.post("/backup/v1/objects/" + HexFormat.of().formatHex(id) + ":complete", "").andExpect(status().isConflict());
        assertThat(put(uploads(prepared).get(0), blob)).isEqualTo(200);
        w.post("/backup/v1/objects/" + HexFormat.of().formatHex(id) + ":complete", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.storedBytes").value(6000)).andExpect(jsonPath("$.reservedBytes").value(0));
        w.post("/backup/v1/objects/" + HexFormat.of().formatHex(id) + ":complete", "").andExpect(status().isOk());
        // a reservation older than an hour is given back at the next announcement
        byte[] stale = BackupFixtures.random(16);
        w.post("/backup/v1/objects:prepare", announce(stale, BackupFixtures.random(3000))).andExpect(status().isOk());
        tx.executeWithoutResult(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            jdbc.update("UPDATE backup_object SET created_at = now() - interval '2 hours' WHERE object_id = ?", stale);
        });
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(3500)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.usage.reservedBytes").value(3500));
        // too large
        w.post("/backup/v1/objects:prepare", "{\"objects\":[{\"objectId\":\"%s\",\"encryptedSize\":%d,\"sha256\":\"%s\"}]}"
                .formatted(BackupFixtures.b64(BackupFixtures.random(16)), 300L << 20, BackupFixtures.b64(BackupFixtures.random(32))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
    }

    @Test
    void anObjectAlreadyInS3IsAdoptedNotUploadedAgain() throws Exception {
        UUID user = betaAccount(10L << 20);
        Writer w = new Writer(user);
        byte[] id = BackupFixtures.random(16);
        byte[] blob = BackupFixtures.random(2500);
        String prepared = w.post("/backup/v1/objects:prepare", announce(id, blob)).andReturn().getResponse().getContentAsString();
        assertThat(put(uploads(prepared).get(0), blob)).isEqualTo(200);
        w.post("/backup/v1/objects/" + HexFormat.of().formatHex(id) + ":complete", "").andExpect(status().isOk());

        // the database is restored to before that upload: S3 still holds the object, the database no longer knows it
        tx.executeWithoutResult(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            jdbc.update("DELETE FROM backup_object WHERE object_id = ?", id);
            jdbc.update("UPDATE backup_usage SET stored_bytes = 0");
        });
        // the device republishes with the same identifier: adopted, nothing to send, counted once
        w.post("/backup/v1/objects:prepare", announce(id, blob)).andExpect(status().isOk())
                .andExpect(jsonPath("$.uploads[0].alreadyUploaded").value(true))
                .andExpect(jsonPath("$.uploads[0].url").doesNotExist())
                .andExpect(jsonPath("$.usage.storedBytes").value(2500)).andExpect(jsonPath("$.usage.reservedBytes").value(0));
        assertThat(objectStatus(user, id)).isEqualTo("AVAILABLE");
        w.commit(List.of(Entry.of(UUID.randomUUID(), 0, id))).andExpect(status().isOk());

        // the same identifier with another size or content is not that object: refused, never overwritten
        tx.executeWithoutResult(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            jdbc.update("DELETE FROM backup_file");
            jdbc.update("DELETE FROM backup_object WHERE object_id = ?", id);
        });
        w.post("/backup/v1/objects:prepare", announce(id, BackupFixtures.random(2500))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OBJECT_ID_TAKEN"));
        w.post("/backup/v1/objects:prepare", announce(id, BackupFixtures.random(2400))).andExpect(status().isConflict());
        // a fresh upload says it needs sending
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(100)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.uploads[0].alreadyUploaded").value(false));
    }

    @Test
    void anotherAccountCannotConfirmNorDownloadAnObjectAndDevicesDeclareTheirDisk() throws Exception {
        UUID owner = betaAccount(10L << 20);
        Writer w = new Writer(owner);
        byte[] o1 = w.upload(1000);
        Writer other = new Writer(betaAccount(10L << 20));
        other.post("/backup/v1/objects/" + HexFormat.of().formatHex(o1) + ":complete", "").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("UNKNOWN_OBJECT"));
        other.post("/backup/v1/objects:download", "{\"objectIds\":[\"%s\"]}".formatted(BackupFixtures.b64(o1)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("OBJECT_NOT_AVAILABLE"));

        mvc.perform(w.device.call(HttpMethod.PUT, "/backup/v1/devices/self/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"diskEncryption\":\"OFF\",\"os\":\"windows\"}")).andExpect(status().isNoContent());
        mvc.perform(w.device.call(HttpMethod.PUT, "/backup/v1/devices/self/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"diskEncryption\":\"MAYBE\"}")).andExpect(status().isBadRequest());
        String disk = tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, owner.toString());
            return jdbc.queryForObject("SELECT disk_encryption || '/' || os FROM backup_device WHERE grant_id = ?", String.class,
                    w.device.grantId);
        });
        assertThat(disk).isEqualTo("OFF/windows");
    }
}
