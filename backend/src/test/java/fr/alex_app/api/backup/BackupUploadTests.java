package fr.alex_app.api.backup;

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

import fr.alex_app.api.backup.crypto.CommitBody;
import fr.alex_app.api.oauth.AccessTokenIssuer;
import fr.alex_app.api.oauth.GrantRepository;

/**
 * Phase 3, server side (plugin's BACKUP-PLAN.md): objects announced, uploaded to S3 and confirmed, files committed on
 * the chain's head with optimistic locks, the journal read back by whole commits, quota and every refusal. The
 * device's encryption is not needed here: the server only sees ciphertexts, so random bytes stand for them.
 */
class BackupUploadTests extends BackupWriterTest {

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
        w.post("/backup/v1/objects:prepare", announceKnown(id, blob)).andExpect(status().isOk())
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
        w.post("/backup/v1/objects:prepare", announceKnown(id, BackupFixtures.random(2500))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OBJECT_ID_TAKEN"));
        w.post("/backup/v1/objects:prepare", announceKnown(id, BackupFixtures.random(2400))).andExpect(status().isConflict());
        // a fresh upload says it needs sending
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(100)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.uploads[0].alreadyUploaded").value(false));
    }

    @Test
    void manyUploadsAreConfirmedAtOnce() throws Exception {
        UUID user = betaAccount(10L << 20);
        Writer w = new Writer(user);
        List<byte[]> ids = new ArrayList<>();
        List<byte[]> blobs = new ArrayList<>();
        StringBuilder announced = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            ids.add(BackupFixtures.random(16));
            blobs.add(BackupFixtures.random(100 + i));
            String one = announce(ids.get(i), blobs.get(i));
            announced.append(announced.isEmpty() ? "" : ",").append(one, one.indexOf('[') + 1, one.lastIndexOf(']'));
        }
        String prepared = w.post("/backup/v1/objects:prepare", "{\"objects\":[" + announced + "]}").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> urls = uploads(prepared);
        String all = ids.stream().map(BackupFixtures::b64).map(x -> "\"" + x + "\"").collect(java.util.stream.Collectors.joining(","));
        // not uploaded yet: refused, nothing confirmed
        assertThat(put(urls.get(0), blobs.get(0))).isEqualTo(200);
        w.post("/backup/v1/objects:complete", "{\"objectIds\":[" + all + "]}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OBJECT_NOT_UPLOADED"));
        assertThat(objectStatus(user, ids.get(0))).isEqualTo("PENDING");
        for (int i = 1; i < 3; i++) {
            assertThat(put(urls.get(i), blobs.get(i))).isEqualTo(200);
        }
        w.post("/backup/v1/objects:complete", "{\"objectIds\":[" + all + "]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.storedBytes").value(303)).andExpect(jsonPath("$.reservedBytes").value(0));
        for (byte[] id : ids) {
            assertThat(objectStatus(user, id)).isEqualTo("AVAILABLE");
        }
        // idempotent; an unknown object is refused
        w.post("/backup/v1/objects:complete", "{\"objectIds\":[" + all + "]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.storedBytes").value(303));
        w.post("/backup/v1/objects:complete", "{\"objectIds\":[\"" + BackupFixtures.b64(BackupFixtures.random(16)) + "\"]}")
                .andExpect(status().isNotFound());
        // a fresh identifier is not looked for in S3: an upload URL, even if the device does not say "known"
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(10)))
                .andExpect(jsonPath("$.uploads[0].alreadyUploaded").value(false));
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
