package fr.alex_app.api.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

/**
 * Phase 7 (plugin's BACKUP-PLAN.md): the backup on the account page, from what the server knows, and its alerts by
 * email (quota at 80 % and 100 % once per crossing, late device once, rollback and mass deletion reported by a device).
 */
class BackupAccountTests extends BackupWriterTest {

    @Autowired
    BackupMaintenance maintenance;

    private int emails(UUID user, String template) {
        return jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE user_id = ? AND template = ?", Integer.class, user, template);
    }

    @Test
    void theAccountPageShowsTheMirrorItsDevicesUsageAndEvents() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        w.commit(List.of(Entry.of(UUID.randomUUID(), 0, w.upload(64)), Entry.of(UUID.randomUUID(), 0, w.upload(100))))
                .andExpect(status().isOk());
        mvc.perform(w.device.call(HttpMethod.PUT, "/backup/v1/vault/label").contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayLabel\":\"Cabinet\"}")).andExpect(status().isNoContent());
        mvc.perform(w.device.call(HttpMethod.PUT, "/backup/v1/vault/label").contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayLabel\":\"" + "x".repeat(65) + "\"}")).andExpect(status().isBadRequest());
        // before any reception the device has verified nothing; after one, the same head as the mirror
        mvc.perform(get("/account/backup").cookie(site)).andExpect(status().isOk())
                .andExpect(jsonPath("$.vault.displayLabel").value("Cabinet")).andExpect(jsonPath("$.vault.files").value(2))
                .andExpect(jsonPath("$.vault.storedBytes").value(164)).andExpect(jsonPath("$.vault.quotaBytes").value(10_000_000))
                .andExpect(jsonPath("$.vault.lastCommitDevice").isNotEmpty())
                .andExpect(jsonPath("$.vault.lastFileAt").isNotEmpty())
                .andExpect(jsonPath("$.devices[0].state").value("never"));
        w.get("/backup/v1/changes?since=0").andExpect(status().isOk());
        String page = mvc.perform(get("/account/backup").cookie(site)).andExpect(jsonPath("$.devices[0].state").value("ok"))
                .andExpect(jsonPath("$.usage[0].uploadedBytes").value(164))
                .andExpect(jsonPath("$.events[?(@.kind == 'VAULT_CREATED')]").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        var json = com.nimbusds.jose.util.JSONObjectUtils.parse(page);
        String headPrint = (String) ((java.util.Map<?, ?>) json.get("vault")).get("headPrint");
        assertThat(headPrint).hasSize(8).isEqualTo(BackupOverview.print(w.headToken));
        assertThat(page).contains("\"headPrint\":\"" + headPrint + "\"");
    }

    @Test
    void quotaAlertsAreSentOncePerCrossing() throws Exception {
        UUID user = betaAccount(160);
        Writer w = new Writer(user);
        w.upload(64);
        assertThat(emails(user, "BACKUP_QUOTA_80")).isZero();
        w.upload(64); // 128 of 160: 80 %
        w.upload(16);
        assertThat(emails(user, "BACKUP_QUOTA_80")).isOne();
        // the next upload does not fit: refused, and the lawyer told once
        byte[] id = BackupFixtures.random(16);
        w.post("/backup/v1/objects:prepare", announce(id, BackupFixtures.random(64))).andExpect(status().isConflict());
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(64))).andExpect(status().isConflict());
        assertThat(emails(user, "BACKUP_QUOTA_FULL")).isOne();
        mvc.perform(get("/account/backup").cookie(site)).andExpect(jsonPath("$.events[?(@.kind == 'QUOTA_REACHED')]").isNotEmpty());
        // space freed (quota raised): the daily task lowers the level, a later crossing is told again
        jdbc.update("UPDATE app_user SET backup_quota_bytes = 10000000 WHERE id = ?", user);
        tx.execute(s -> maintenance.upkeep(user));
        jdbc.update("UPDATE app_user SET backup_quota_bytes = 160 WHERE id = ?", user);
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(64))).andExpect(status().isConflict());
        assertThat(emails(user, "BACKUP_QUOTA_FULL")).isEqualTo(2);
    }

    @Test
    void devicesReportRollbacksAndMassDeletionsAndLateDevicesAreTold() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        w.post("/backup/v1/events", "{\"kind\":\"ROLLBACK_DETECTED\"}").andExpect(status().isNoContent());
        w.post("/backup/v1/events", "{\"kind\":\"MASS_DELETE\",\"files\":120}").andExpect(status().isNoContent());
        w.post("/backup/v1/events", "{\"kind\":\"VAULT_DELETED\"}").andExpect(status().isBadRequest());
        assertThat(emails(user, "BACKUP_ROLLBACK")).isOne();
        assertThat(emails(user, "BACKUP_MASS_DELETE")).isOne();
        mvc.perform(get("/account/backup").cookie(site)).andExpect(jsonPath("$.events[0].kind").value("MASS_DELETE"))
                .andExpect(jsonPath("$.events[0].detail").value("{\"files\": 120}"));

        w.get("/backup/v1/changes?since=0").andExpect(status().isOk());
        tx.execute(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            return jdbc.update("UPDATE backup_device SET last_pull_at = now() - interval '31 days'");
        });
        tx.execute(s -> maintenance.upkeep(user));
        tx.execute(s -> maintenance.upkeep(user));
        assertThat(emails(user, "BACKUP_DEVICE_LATE")).isOne();
        mvc.perform(get("/account/backup").cookie(site)).andExpect(jsonPath("$.devices[0].state").value("late"));
    }

    @Test
    void deviceStates() {
        java.time.Instant now = java.time.Instant.parse("2027-01-01T00:00:00Z");
        assertThat(BackupOverview.state(null, now)).isEqualTo("never");
        assertThat(BackupOverview.state(now.minusSeconds(86_400), now)).isEqualTo("ok");
        assertThat(BackupOverview.state(now.minus(java.time.Duration.ofDays(31)), now)).isEqualTo("late");
        assertThat(BackupOverview.state(now.minus(java.time.Duration.ofDays(181)), now)).isEqualTo("resync");
        assertThat(BackupAlerts.level(79, 100, false)).isZero();
        assertThat(BackupAlerts.level(80, 100, false)).isOne();
        assertThat(BackupAlerts.level(100, 100, false)).isEqualTo(2);
        assertThat(BackupAlerts.level(10, 100, true)).isEqualTo(2);
        assertThat(BackupAlerts.level(10, 0, false)).isZero();
    }
}
