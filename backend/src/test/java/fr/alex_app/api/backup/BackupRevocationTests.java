package fr.alex_app.api.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

/**
 * Phase 6, server side (plugin's BACKUP-PLAN.md): a revoked device is refused at its next request, before its token
 * expires; the mirror needs a rotation and refuses writes until then; a remaining device rotates for exactly the
 * remaining devices; the revoked device may only report the wipe it was asked for.
 */
class BackupRevocationTests extends BackupWriterTest {

    /** A second device of the same account, added to the keyring by `w`. */
    private BackupDevice second(Writer w) throws Exception {
        BackupDevice b = new BackupDevice(issuer, grants, w.device.userId, "USER", "BACKUP_BETA");
        mvc.perform(w.device.call(HttpMethod.PUT, "/backup/v1/keyring/0/devices/" + b.grantId).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"header":"%s","tag":"%s","devicePub":"%s","envDev":"%s"}""".formatted(
                        BackupFixtures.b64(BackupFixtures.keyringHeader(w.vaultId, 0, w.recPub, List.of(w.device, b))),
                        BackupFixtures.b64(BackupFixtures.random(32)), BackupFixtures.b64(b.devicePub),
                        BackupFixtures.b64(BackupFixtures.random(141)))))
                .andExpect(status().isOk());
        return b;
    }

    private String rotation(Writer w, long epoch, List<BackupDevice> devices) throws Exception {
        StringBuilder wrapped = new StringBuilder();
        for (BackupDevice d : devices) {
            wrapped.append(wrapped.isEmpty() ? "" : ",").append("""
                    {"grantId":"%s","envDev":"%s"}""".formatted(d.grantId, BackupFixtures.b64(BackupFixtures.random(141))));
        }
        return """
                {"header":"%s","tag":"%s","envRec":"%s","prevKey":"%s","devices":[%s]}""".formatted(
                BackupFixtures.b64(BackupFixtures.keyringHeader(w.vaultId, epoch, w.recPub, devices)),
                BackupFixtures.b64(BackupFixtures.random(32)), BackupFixtures.b64(BackupFixtures.random(141)),
                BackupFixtures.b64(BackupFixtures.random(62)), wrapped);
    }

    private int emails(UUID user, String template) {
        return jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE user_id = ? AND template = ?", Integer.class, user, template);
    }

    @Test
    void aRevokedDeviceIsRefusedAtOnceAndTheMirrorWaitsForARotation() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        byte[] object = w.upload(64);
        w.commit(List.of(Entry.of(UUID.randomUUID(), 0, object))).andExpect(status().isOk());
        BackupDevice b = second(w);
        w.get("/backup/v1/devices").andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[?(@.self == true)].holdsKey").value(true));

        // a device cannot revoke itself; A revokes B, with a wipe
        mvc.perform(w.device.call(HttpMethod.POST, "/backup/v1/devices/" + w.device.grantId + ":revoke")).andExpect(status().isConflict());
        mvc.perform(w.device.call(HttpMethod.POST, "/backup/v1/devices/" + b.grantId + ":revoke").contentType(MediaType.APPLICATION_JSON)
                .content("{\"wipe\":true}")).andExpect(status().isNoContent());
        // B's still valid token is refused, and told to wipe
        mvc.perform(b.call(HttpMethod.GET, "/backup/v1/head")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEVICE_REVOKED")).andExpect(jsonPath("$.wipe").value(true));
        assertThat(emails(user, "DEVICE_REVOKED")).isEqualTo(1);

        // writes refused until the rotation
        w.get("/backup/v1/head").andExpect(jsonPath("$.rotationRequired").value(true));
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(64))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROTATION_REQUIRED"));

        // B reports its wipe: the only call it may make, once
        mvc.perform(b.call(HttpMethod.POST, "/backup/v1/devices/self:wiped")).andExpect(status().isNoContent());
        mvc.perform(b.call(HttpMethod.POST, "/backup/v1/devices/self:wiped")).andExpect(status().isForbidden());

        // rotation: exactly the remaining devices, the next epoch only
        mvc.perform(w.device.call(HttpMethod.PUT, "/backup/v1/keyring/1").contentType(MediaType.APPLICATION_JSON)
                .content(rotation(w, 1, List.of(w.device, b)))).andExpect(status().isBadRequest());
        mvc.perform(w.device.call(HttpMethod.PUT, "/backup/v1/keyring/2").contentType(MediaType.APPLICATION_JSON)
                .content(rotation(w, 2, List.of(w.device)))).andExpect(status().isConflict());
        mvc.perform(w.device.call(HttpMethod.PUT, "/backup/v1/keyring/1").contentType(MediaType.APPLICATION_JSON)
                .content(rotation(w, 1, List.of(w.device)))).andExpect(status().isOk()).andExpect(jsonPath("$.epoch").value(1))
                .andExpect(jsonPath("$.devices.length()").value(1));
        w.get("/backup/v1/vault").andExpect(jsonPath("$.epoch").value(1)).andExpect(jsonPath("$.rotationRequired").value(false))
                .andExpect(jsonPath("$.reencryption.oldObjects").value(1)).andExpect(jsonPath("$.reencryption.before").isNotEmpty());

        // writes resume at the new epoch only
        w.post("/backup/v1/objects:prepare", announce(BackupFixtures.random(16), BackupFixtures.random(64))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EPOCH_CHANGED"));
        w.epoch = 1;
        byte[] reencrypted = w.upload(64);
        assertThat(reencrypted).isNotNull();
    }

    @Test
    void revokingFromTheSiteAlsoRequiresARotationButSigningOutDoesNot() throws Exception {
        UUID user = betaAccount(10_000_000);
        Writer w = new Writer(user);
        BackupDevice b = second(w);
        mvc.perform(delete("/account/devices/" + b.grantId).cookie(site).with(csrf())).andExpect(status().isNoContent());
        w.get("/backup/v1/head").andExpect(jsonPath("$.rotationRequired").value(true));
        mvc.perform(b.call(HttpMethod.GET, "/backup/v1/head")).andExpect(jsonPath("$.wipe").doesNotExist());

        UUID other = betaAccount(10_000_000);
        Writer x = new Writer(other);
        BackupDevice y = second(x);
        grants.revoke(y.grantId, "SIGN_OUT", java.time.Instant.now());
        x.get("/backup/v1/head").andExpect(jsonPath("$.rotationRequired").value(false));
    }
}
