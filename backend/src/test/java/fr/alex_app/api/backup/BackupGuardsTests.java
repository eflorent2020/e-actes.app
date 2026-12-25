package fr.alex_app.api.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import com.nimbusds.jose.util.JSONObjectUtils;

import fr.alex_app.api.backup.storage.S3ObjectStorage;

/**
 * Phase 5, server side (plugin's BACKUP-PLAN.md): quarantine of mass destructions, confirmed or restored from the
 * site; replacing and deleting the mirror only once confirmed on the site; erasing of orphans after their grace
 * period, purge of old deletion marks, reconciliation with the bucket.
 */
class BackupGuardsTests extends BackupWriterTest {

    @Autowired
    BackupMaintenance maintenance;

    @Autowired
    S3ObjectStorage storage;

    /** A mirror of `n` files, each with its own uploaded content; returns their ids and objects. */
    private List<Entry> files(Writer w, int n) throws Exception {
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(Entry.of(UUID.randomUUID(), 0, w.upload(64)));
        }
        w.commit(out).andExpect(status().isOk());
        return out;
    }

    private <T> T as(UUID user, java.util.function.Supplier<T> query) {
        return tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            return query.get();
        });
    }

    private String account() throws Exception {
        return mvc.perform(get("/account/backup").cookie(site)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void aMassDestructionIsQuarantinedThenConfirmedFromTheSite() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        List<Entry> live = files(w, 30);
        // 1 of 30 deleted: under 10 %, an ordinary deletion
        w.commit(List.of(new Entry(live.get(0).fileId(), 1, BackupFixtures.random(180), null))).andExpect(status().isOk());
        assertThat(objectStatus(user, live.get(0).objectId())).isEqualTo("ORPHAN");
        // 3 more within the hour: 4 of 30, over 10 %, quarantined, contents kept
        List<Entry> wipe = live.subList(1, 4).stream().map(e -> new Entry(e.fileId(), 1, BackupFixtures.random(180), null)).toList();
        w.commit(wipe).andExpect(status().isOk());
        assertThat(objectStatus(user, live.get(1).objectId())).isEqualTo("QUARANTINED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE user_id = ? AND template = 'BACKUP_QUARANTINE'", Integer.class, user)).isOne();
        String page = account();
        assertThat(JSONObjectUtils.parse(page).get("quarantine")).isNotNull();
        long n = ((Number) ((java.util.Map<?, ?>) JSONObjectUtils.parse(page).get("quarantine")).get("n")).longValue();
        // the device sees the entries and their previous state; restoring was not asked
        w.get("/backup/v1/quarantine").andExpect(status().isOk()).andExpect(jsonPath("$.entries.length()").value(3))
                .andExpect(jsonPath("$.entries[0].prevObjectId").isNotEmpty()).andExpect(jsonPath("$.decision").value("PENDING"));
        w.post("/backup/v1/quarantine:restored", "{\"n\":" + n + "}").andExpect(status().isConflict());
        // confirmed on the site: the contents become orphans, erased after the grace period
        mvc.perform(post("/account/backup/quarantine/" + n + ":confirm").cookie(site).with(csrf())).andExpect(status().isNoContent());
        assertThat(objectStatus(user, live.get(1).objectId())).isEqualTo("ORPHAN");
        w.get("/backup/v1/quarantine").andExpect(status().isNoContent());
        assertThat(as(user, () -> jdbc.queryForObject("SELECT count(*) FROM backup_gc WHERE user_id = ?", Integer.class, user))).isEqualTo(4);
    }

    @Test
    void aQuarantineRestoredByADeviceReusesThePreviousObjects() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        List<Entry> live = files(w, 20);
        List<Entry> wipe = live.subList(0, 5).stream().map(e -> new Entry(e.fileId(), 1, BackupFixtures.random(180), null)).toList();
        w.commit(wipe).andExpect(status().isOk());
        String page = account();
        long n = ((Number) ((java.util.Map<?, ?>) JSONObjectUtils.parse(page).get("quarantine")).get("n")).longValue();
        mvc.perform(post("/account/backup/quarantine/" + n + ":restore").cookie(site).with(csrf())).andExpect(status().isNoContent());
        w.get("/backup/v1/quarantine").andExpect(jsonPath("$.decision").value("RESTORE"));
        // the device re-commits the previous state: the quarantined objects are used again
        List<Entry> back = live.subList(0, 5).stream().map(e -> Entry.of(e.fileId(), 2, e.objectId())).toList();
        w.commit(back).andExpect(status().isOk());
        w.post("/backup/v1/quarantine:restored", "{\"n\":" + n + "}").andExpect(status().isNoContent());
        assertThat(objectStatus(user, live.get(0).objectId())).isEqualTo("AVAILABLE");
        w.get("/backup/v1/quarantine").andExpect(status().isNoContent());
    }

    @Test
    void replacingOrDeletingTheMirrorWaitsForTheSite() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        files(w, 2);
        String prefix = as(user, () -> jdbc.queryForObject("SELECT storage_prefix FROM backup_vault", String.class));
        UUID newVault = UUID.randomUUID();
        byte[] recPub = BackupFixtures.randomPublicKey();
        String body = """
                {"vaultId":"%s","recoveryPub":"%s","keyring":{"header":"%s","tag":"%s","envRec":"%s"},
                 "device":{"devicePub":"%s","envDev":"%s"}}""".formatted(newVault, BackupFixtures.b64(recPub),
                BackupFixtures.b64(BackupFixtures.keyringHeader(newVault, 0, recPub, List.of(w.device))),
                BackupFixtures.b64(BackupFixtures.random(32)), BackupFixtures.b64(BackupFixtures.random(141)),
                BackupFixtures.b64(w.device.devicePub), BackupFixtures.b64(BackupFixtures.random(141)));
        String asked = mvc.perform(w.device.call(HttpMethod.POST, "/backup/v1/vault:replace").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING")).andReturn().getResponse().getContentAsString();
        String id = (String) JSONObjectUtils.parse(asked).get("id");
        // nothing changed yet
        w.get("/backup/v1/vault").andExpect(jsonPath("$.vaultId").value(w.vaultId.toString()));
        mvc.perform(post("/account/backup/confirmations/" + id).cookie(site).with(csrf())).andExpect(status().isNoContent());
        w.get("/backup/v1/vault").andExpect(jsonPath("$.vaultId").value(newVault.toString())).andExpect(jsonPath("$.headN").value(0));
        w.get("/backup/v1/confirmations/" + id).andExpect(jsonPath("$.status").value("CONFIRMED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM backup_purge WHERE storage_prefix = ?", Integer.class, prefix)
                + (storage.list(prefix).isEmpty() ? 1 : 0)).isPositive();

        // delete, then cancelled: the mirror stays; delete again and confirm: gone
        String del = mvc.perform(w.device.call(HttpMethod.DELETE, "/backup/v1/vault")).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String delId = (String) JSONObjectUtils.parse(del).get("id");
        mvc.perform(post("/account/backup/confirmations/" + delId + ":cancel").cookie(site).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post("/account/backup/confirmations/" + delId).cookie(site).with(csrf())).andExpect(status().isNotFound());
        w.get("/backup/v1/vault").andExpect(status().isOk());
        delId = (String) JSONObjectUtils.parse(mvc.perform(w.device.call(HttpMethod.DELETE, "/backup/v1/vault"))
                .andReturn().getResponse().getContentAsString()).get("id");
        mvc.perform(post("/account/backup/confirmations/" + delId).cookie(site).with(csrf())).andExpect(status().isNoContent());
        assertThat(JSONObjectUtils.parse(account()).get("mirror")).isEqualTo(false);
    }

    @Test
    void orphansAreErasedAfterTheirGraceAndTheBucketIsReconciled() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        List<Entry> live = files(w, 2);
        w.commit(List.of(new Entry(live.get(0).fileId(), 1, BackupFixtures.random(180), null))).andExpect(status().isOk());
        String prefix = as(user, () -> jdbc.queryForObject("SELECT storage_prefix FROM backup_vault", String.class));
        // due now: erased from S3, DELETED, out of the quota
        jdbc.update("UPDATE backup_gc SET due_at = now() - interval '1 minute' WHERE user_id = ?", user);
        maintenance.erase();
        assertThat(objectStatus(user, live.get(0).objectId())).isEqualTo("DELETED");
        assertThat(storage.list(prefix)).hasSize(1);
        // an old deletion mark is purged; reconciliation finds nothing missing
        as(user, () -> jdbc.update("UPDATE backup_file SET updated_at = now() - interval '200 days' WHERE deleted"));
        int[] r = tx.execute(s -> maintenance.upkeep(user));
        assertThat(r).containsExactly(1, 0, 0);
        assertThat(as(user, () -> jdbc.queryForObject("SELECT stored_bytes FROM backup_usage", Long.class))).isEqualTo(
                as(user, () -> jdbc.queryForObject("SELECT encrypted_size FROM backup_object WHERE status = 'AVAILABLE'", Long.class)));
    }

    @Test
    void anObjectNeverCommittedBecomesAnOrphanAfterADay() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        List<Entry> live = files(w, 1);
        byte[] lost = w.upload(64); // its commit was refused, and the retry used another object
        as(user, () -> jdbc.update("UPDATE backup_object SET created_at = now() - interval '2 days'"));
        tx.execute(s -> maintenance.upkeep(user));
        assertThat(objectStatus(user, lost)).isEqualTo("ORPHAN");
        assertThat(objectStatus(user, live.get(0).objectId())).isEqualTo("AVAILABLE");
        assertThat(as(user, () -> jdbc.queryForObject("SELECT count(*) FROM backup_gc WHERE user_id = ?", Integer.class, user))).isOne();
    }

    @Test
    void quarantineThresholds() {
        assertThat(Quarantine.applies(0, 500, 10)).isFalse();
        assertThat(Quarantine.applies(1, 200, 100_000)).isTrue();
        assertThat(Quarantine.applies(1, 199, 100_000)).isFalse();
        assertThat(Quarantine.applies(3, 0, 20)).isTrue();
        assertThat(Quarantine.applies(2, 0, 20)).isFalse();
        assertThat(Quarantine.applies(5, 0, 19)).isFalse();
    }
}
