package app.eactes.api.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import app.eactes.api.IntegrationTest;
import app.eactes.api.backup.storage.BackupPurgeWorker;
import app.eactes.api.backup.storage.S3ObjectStorage;
import app.eactes.api.oauth.AccessTokenIssuer;
import app.eactes.api.oauth.GrantRepository;
import jakarta.servlet.http.Cookie;

/**
 * Phase 2's end (plugin's BACKUP-PLAN.md): a beta account creates its mirror and keyring, gets a presigned URL and
 * uploads an object to a real S3-compatible store (Garage); another account sees none of it. Uploads are bound to
 * their size and SHA-256; deleting the account erases the mirror's objects.
 */
class BackupStorageTests extends IntegrationTest {

    static final GarageContainer GARAGE = new GarageContainer();

    static {
        GARAGE.start();
    }

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("eactes.backup.s3.endpoint", GARAGE::endpoint);
        registry.add("eactes.backup.s3.region", () -> "garage");
        registry.add("eactes.backup.s3.bucket", () -> GarageContainer.BUCKET);
        registry.add("eactes.backup.s3.path-style", () -> "true");
        registry.add("eactes.backup.s3.access-key", () -> GarageContainer.API_KEY);
        registry.add("eactes.backup.s3.secret-key", () -> GarageContainer.API_SECRET);
        registry.add("eactes.backup.s3.gc-access-key", () -> GarageContainer.GC_KEY);
        registry.add("eactes.backup.s3.gc-secret-key", () -> GarageContainer.GC_SECRET);
    }

    /** Headers the JDK client sets by itself and refuses to be given. */
    private static final Set<String> RESTRICTED = Set.of("host", "content-length");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Autowired
    S3ObjectStorage storage;

    @Autowired
    BackupPurgeWorker purge;

    @Autowired
    AccessTokenIssuer issuer;

    @Autowired
    GrantRepository grants;

    @Autowired
    TransactionTemplate tx;

    private UUID account(String email) throws Exception {
        registeredUser(email, "USER", "BACKUP_BETA");
        return jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
    }

    private void createVault(BackupDevice d) throws Exception {
        UUID vaultId = UUID.randomUUID();
        byte[] recPub = BackupFixtures.randomPublicKey();
        String body = """
                {"vaultId":"%s","recoveryPub":"%s","keyring":{"header":"%s","tag":"%s","envRec":"%s"},
                 "device":{"devicePub":"%s","envDev":"%s"}}""".formatted(vaultId, BackupFixtures.b64(recPub),
                BackupFixtures.b64(BackupFixtures.keyringHeader(vaultId, 0, recPub, List.of(d))),
                BackupFixtures.b64(BackupFixtures.random(32)), BackupFixtures.b64(BackupFixtures.random(141)),
                BackupFixtures.b64(d.devicePub), BackupFixtures.b64(BackupFixtures.random(141)));
        mvc.perform(d.call(HttpMethod.PUT, "/backup/v1/vault").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private String prefixOf(UUID user) {
        return tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            return jdbc.query("SELECT storage_prefix FROM backup_vault", (rs, n) -> rs.getString(1)).stream().findFirst().orElse(null);
        });
    }

    private static int put(S3ObjectStorage.Upload upload, byte[] body) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(upload.url().toURI()).PUT(HttpRequest.BodyPublishers.ofByteArray(body));
        upload.headers().forEach((name, values) -> {
            if (!RESTRICTED.contains(name.toLowerCase())) {
                values.forEach(v -> req.header(name, v));
            }
        });
        return HTTP.send(req.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static byte[] sha256(byte[] b) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(b);
    }

    @Test
    void aMirrorGetsAPresignedUploadAndAnotherAccountSeesNothing() throws Exception {
        UUID owner = account(uniqueEmail());
        BackupDevice a = new BackupDevice(issuer, grants, owner, "USER", "BACKUP_BETA");
        createVault(a);
        String prefix = prefixOf(owner);
        assertThat(prefix).matches("[0-9a-f]{32}");

        byte[] objectId = BackupFixtures.random(16);
        byte[] blob = BackupFixtures.random(4096);
        S3ObjectStorage.Upload upload = storage.presignPut(prefix, objectId, blob.length, sha256(blob));
        assertThat(upload.url().toString()).contains("/" + GarageContainer.BUCKET + "/v1/u/" + prefix + "/o/");
        assertThat(put(upload, blob)).isEqualTo(200);

        S3ObjectStorage.Head head = storage.head(prefix, objectId).orElseThrow();
        assertThat(head.size()).isEqualTo(blob.length);
        byte[] downloaded = HTTP.send(HttpRequest.newBuilder(storage.presignGet(prefix, objectId).toURI()).build(),
                HttpResponse.BodyHandlers.ofByteArray()).body();
        assertThat(downloaded).isEqualTo(blob);
        assertThat(storage.head(prefix, BackupFixtures.random(16))).isEmpty();

        // another account: no mirror, and its transactions cannot even see the owner's prefix
        UUID otherUser = account(uniqueEmail());
        BackupDevice other = new BackupDevice(issuer, grants, otherUser, "USER", "BACKUP_BETA");
        mvc.perform(other.call(HttpMethod.GET, "/backup/v1/vault")).andExpect(status().isNotFound());
        assertThat(prefixOf(otherUser)).isNull();
    }

    @Test
    void anUploadIsBoundToItsSizeAndChecksum() throws Exception {
        UUID owner = account(uniqueEmail());
        createVault(new BackupDevice(issuer, grants, owner, "USER", "BACKUP_BETA"));
        String prefix = prefixOf(owner);
        byte[] blob = BackupFixtures.random(1024);

        byte[] otherBody = BackupFixtures.random(1024);
        byte[] id1 = BackupFixtures.random(16);
        assertThat(put(storage.presignPut(prefix, id1, blob.length, sha256(blob)), otherBody)).isBetween(400, 499);
        assertThat(storage.head(prefix, id1)).isEmpty();

        byte[] id2 = BackupFixtures.random(16);
        assertThat(put(storage.presignPut(prefix, id2, blob.length, sha256(blob)), BackupFixtures.random(2048)))
                .isBetween(400, 499);
        assertThat(storage.head(prefix, id2)).isEmpty();
    }

    @Test
    void deletingTheAccountErasesTheMirrorsObjects() throws Exception {
        String email = uniqueEmail();
        Cookie session = registeredUser(email, "USER", "BACKUP_BETA");
        UUID owner = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        createVault(new BackupDevice(issuer, grants, owner, "USER", "BACKUP_BETA"));
        String prefix = prefixOf(owner);
        byte[] id = BackupFixtures.random(16);
        byte[] blob = BackupFixtures.random(512);
        assertThat(put(storage.presignPut(prefix, id, blob.length, sha256(blob)), blob)).isEqualTo(200);

        mvc.perform(postJson("/account/deletion", "{\"password\":\"" + PASSWORD + "\"}").cookie(session))
                .andExpect(status().isAccepted());
        mvc.perform(postJson("/account/deletion/confirm", "{\"token\":\"" + emailedToken(email, "CONFIRM_DELETION") + "\"}"))
                .andExpect(status().isNoContent());

        // erased right after the commit (background), or by a pass of the worker: wait for either
        for (int i = 0; i < 100 && storage.head(prefix, id).isPresent(); i++) {
            purge.runOnce();
            Thread.sleep(100);
        }
        assertThat(storage.head(prefix, id)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM backup_purge WHERE storage_prefix = ?", Integer.class, prefix)).isZero();
    }
}
