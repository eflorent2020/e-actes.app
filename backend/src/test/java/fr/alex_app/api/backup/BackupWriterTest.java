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

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.nimbusds.jose.util.JSONObjectUtils;

import fr.alex_app.api.backup.crypto.CommitBody;
import fr.alex_app.api.oauth.AccessTokenIssuer;
import fr.alex_app.api.oauth.GrantRepository;

/** Accounts and devices that write to their mirror (announce, upload, commit), for the backup's integration tests. */
abstract class BackupWriterTest extends BackupS3Test {

    static final Set<String> RESTRICTED = Set.of("host", "content-length");
    static final HttpClient HTTP = HttpClient.newHttpClient();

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
        final byte[] recPub = BackupFixtures.randomPublicKey();
        long epoch = 0;
        long headN = 0;
        byte[] headToken = new byte[0];

        Writer(UUID user) throws Exception {
            device = new BackupDevice(issuer, grants, user, "USER", "BACKUP_BETA");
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

    /** An announcement of an object the device may have sent before (republishing): S3 checked for adoption. */
    static String announceKnown(byte[] id, byte[] blob) {
        return announce(id, blob).replace("\"}]}", "\",\"known\":true}]}");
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

    /** The site session of the last account created by betaAccount. */
    jakarta.servlet.http.Cookie site;

    protected UUID betaAccount(long quota) throws Exception {
        String email = uniqueEmail();
        site = registeredUser(email, "USER", "BACKUP_BETA");
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        jdbc.update("UPDATE app_user SET backup_quota_bytes = ? WHERE id = ?", quota, user);
        return user;
    }

    protected String objectStatus(UUID user, byte[] id) {
        return tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            return jdbc.queryForObject("SELECT status FROM backup_object WHERE object_id = ?", String.class, id);
        });
    }

}
