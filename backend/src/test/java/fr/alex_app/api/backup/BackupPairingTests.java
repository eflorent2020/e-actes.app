package fr.alex_app.api.backup;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.oauth.AccessTokenIssuer;
import fr.alex_app.api.oauth.GrantRepository;

/**
 * Pairing a new device (plugin's BACKUP-CRYPTO.md §8.2): request, acceptance by a key holder, tag typed with the
 * code, approval that certifies the key; refusals, expiry, roles of each device, isolation between accounts.
 */
class BackupPairingTests extends IntegrationTest {

    @Autowired
    AccessTokenIssuer issuer;

    @Autowired
    GrantRepository grants;

    @Autowired
    TransactionTemplate tx;

    record Mirror(UUID vaultId, byte[] recPub) {
    }

    private UUID account() throws Exception {
        String email = uniqueEmail();
        registeredUser(email, "USER", "BACKUP_BETA");
        return jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
    }

    private BackupDevice device(UUID user) throws Exception {
        return new BackupDevice(issuer, grants, user, "USER", "BACKUP_BETA");
    }

    private Mirror create(BackupDevice a) throws Exception {
        UUID vaultId = UUID.randomUUID();
        byte[] recPub = BackupFixtures.randomPublicKey();
        mvc.perform(a.call(HttpMethod.PUT, "/backup/v1/vault").contentType(MediaType.APPLICATION_JSON).content("""
                {"vaultId":"%s","recoveryPub":"%s","keyring":{"header":"%s","tag":"%s","envRec":"%s"},
                 "device":{"devicePub":"%s","envDev":"%s"}}""".formatted(vaultId, BackupFixtures.b64(recPub),
                BackupFixtures.b64(BackupFixtures.keyringHeader(vaultId, 0, recPub, List.of(a))),
                BackupFixtures.b64(BackupFixtures.random(32)), BackupFixtures.b64(BackupFixtures.random(141)),
                BackupFixtures.b64(a.devicePub), BackupFixtures.b64(BackupFixtures.random(141)))))
                .andExpect(status().isOk());
        return new Mirror(vaultId, recPub);
    }

    private ResultActions send(BackupDevice d, HttpMethod method, String path, String json) throws Exception {
        var req = d.call(method, path);
        return mvc.perform(json == null ? req : req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions ask(BackupDevice d, UUID requestId) throws Exception {
        return send(d, HttpMethod.POST, "/backup/v1/pairing",
                "{\"requestId\":\"%s\",\"devicePub\":\"%s\"}".formatted(requestId, BackupFixtures.b64(d.devicePub)));
    }

    private String approveBody(Mirror m, List<BackupDevice> devices) throws Exception {
        return "{\"header\":\"%s\",\"tag\":\"%s\",\"envDev\":\"%s\"}".formatted(
                BackupFixtures.b64(BackupFixtures.keyringHeader(m.vaultId(), 0, m.recPub(), devices)),
                BackupFixtures.b64(BackupFixtures.random(32)), BackupFixtures.b64(BackupFixtures.random(141)));
    }

    @Test
    void aNewDeviceIsPairedByAnAuthorizedOne() throws Exception {
        UUID user = account();
        BackupDevice a = device(user);
        Mirror m = create(a);
        BackupDevice b = device(user);
        UUID id = UUID.randomUUID();

        ask(b, id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.grantId").value(b.grantId.toString()));
        // the new device holds no key: it cannot list, accept or approve
        send(b, HttpMethod.GET, "/backup/v1/pairing", null).andExpect(status().isForbidden());
        send(b, HttpMethod.POST, "/backup/v1/pairing/" + id + ":accept", null).andExpect(status().isForbidden());
        // no tag before the authorized device accepted (and shows the code)
        send(b, HttpMethod.PUT, "/backup/v1/pairing/" + id + "/tag", "{\"tag\":\"%s\"}".formatted(BackupFixtures.b64(BackupFixtures.random(32))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAIRING_PENDING"));

        send(a, HttpMethod.GET, "/backup/v1/pairing", null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].requestId").value(id.toString())).andExpect(jsonPath("$[0].deviceName").isNotEmpty())
                .andExpect(jsonPath("$[0].devicePub").value(BackupFixtures.b64(b.devicePub)));
        send(a, HttpMethod.POST, "/backup/v1/pairing/" + id + ":accept", null).andExpect(jsonPath("$.status").value("ACCEPTED"));
        String tag = BackupFixtures.b64(BackupFixtures.random(32));
        send(b, HttpMethod.PUT, "/backup/v1/pairing/" + id + "/tag", "{\"tag\":\"%s\"}".formatted(tag))
                .andExpect(jsonPath("$.status").value("CODE_SENT"));
        send(a, HttpMethod.GET, "/backup/v1/pairing/" + id, null).andExpect(jsonPath("$.tag").value(tag));
        // the new device cannot certify itself
        send(b, HttpMethod.POST, "/backup/v1/pairing/" + id + ":approve", approveBody(m, List.of(a, b))).andExpect(status().isForbidden());
        // the header must list both devices
        send(a, HttpMethod.POST, "/backup/v1/pairing/" + id + ":approve", approveBody(m, List.of(a)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("KEYRING_MISMATCH"));
        send(a, HttpMethod.POST, "/backup/v1/pairing/" + id + ":approve", approveBody(m, List.of(a, b)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.devices.length()").value(2));
        send(b, HttpMethod.GET, "/backup/v1/pairing/" + id, null).andExpect(jsonPath("$.status").value("APPROVED"));
        send(b, HttpMethod.GET, "/backup/v1/keyring", null).andExpect(status().isOk()).andExpect(jsonPath("$.envDev").isNotEmpty());
        // B now holds the key: it can act on the next request
        send(b, HttpMethod.GET, "/backup/v1/pairing", null).andExpect(status().isOk());
    }

    @Test
    void refusedExpiredAndOtherAccounts() throws Exception {
        UUID user = account();
        BackupDevice a = device(user);
        create(a);
        BackupDevice c = device(user);
        UUID refused = UUID.randomUUID();
        ask(c, refused).andExpect(status().isOk());
        send(a, HttpMethod.POST, "/backup/v1/pairing/" + refused + ":refuse", null).andExpect(jsonPath("$.status").value("REFUSED"));
        send(c, HttpMethod.PUT, "/backup/v1/pairing/" + refused + "/tag", "{\"tag\":\"%s\"}".formatted(BackupFixtures.b64(BackupFixtures.random(32))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAIRING_REFUSED"));

        UUID late = UUID.randomUUID();
        ask(c, late).andExpect(status().isOk());
        tx.executeWithoutResult(s -> {
            jdbc.queryForObject("SELECT set_config('eactes.user_id', ?, true)", String.class, user.toString());
            jdbc.update("UPDATE backup_pairing SET expires_at = now() - interval '1 minute' WHERE request_id = ?", late);
        });
        send(c, HttpMethod.GET, "/backup/v1/pairing/" + late, null).andExpect(jsonPath("$.status").value("EXPIRED"));
        send(a, HttpMethod.POST, "/backup/v1/pairing/" + late + ":accept", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAIRING_EXPIRED"));
        send(a, HttpMethod.GET, "/backup/v1/pairing", null).andExpect(jsonPath("$.length()").value(0));

        // another account: no mirror to pair with, and nothing of this one visible
        BackupDevice stranger = device(account());
        ask(stranger, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NO_VAULT"));
        send(stranger, HttpMethod.GET, "/backup/v1/pairing/" + late, null).andExpect(status().isNotFound());
    }
}
