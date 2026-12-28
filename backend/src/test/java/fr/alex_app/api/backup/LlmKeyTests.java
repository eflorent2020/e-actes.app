package fr.alex_app.api.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.llm.auth.ApiKeyFormat;
import fr.alex_app.api.oauth.AccessTokenIssuer;
import fr.alex_app.api.oauth.GrantRepository;
import jakarta.servlet.http.Cookie;

/** CONCEPTION-model-router.md §9.4, §9.5, §19.3, §17 "Clés". */
class LlmKeyTests extends IntegrationTest {

    static final String LLM = "https://api.alex-app.fr/llm";

    @Autowired
    AccessTokenIssuer issuer;

    @Autowired
    GrantRepository grants;

    private UUID routerAccount(String email, Cookie admin) throws Exception {
        registeredUser(email);
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        mvc.perform(postJson("/admin/users/" + user + "/entitlements",
                "{\"productCode\":\"ia-offert\",\"reason\":\"test\"}").cookie(admin)).andExpect(status().isCreated());
        return user;
    }

    private Cookie login(String email) throws Exception {
        return session(mvc.perform(postJson("/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn());
    }

    @Test
    void theFormatCarriesAChecksum() {
        String key = ApiKeyFormat.generate();
        assertThat(key).matches("^alx_[A-Za-z0-9_-]{43}_[0-9A-Za-z]{6}$");
        assertThat(ApiKeyFormat.wellFormed(key)).isTrue();
        char last = key.charAt(key.length() - 1);
        assertThat(ApiKeyFormat.wellFormed(key.substring(0, key.length() - 1) + (last == 'A' ? 'B' : 'A'))).isFalse();
        assertThat(ApiKeyFormat.wellFormed("alx_short")).isFalse();
        assertThat(ApiKeyFormat.wellFormed(null)).isFalse();
    }

    @Test
    void aPersonalKeyIsShownOnceAndOnlyOpensTheRouterWithTheRole() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String byokEmail = uniqueEmail();
        Cookie byok = registeredUser(byokEmail);
        mvc.perform(postJson("/account/llm/keys", "{\"name\":\"Continue\"}").cookie(byok))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LLM_ACCESS_REQUIRED"));

        String email = uniqueEmail();
        UUID user = routerAccount(email, admin);
        Cookie site = login(email);
        MvcResult created = mvc.perform(postJson("/account/llm/keys", "{\"name\":\"Continue\",\"expiresInDays\":30}")
                .cookie(site)).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store"))).andReturn();
        String key = JsonPath.read(created.getResponse().getContentAsString(), "$.key");
        String keyId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        assertThat(ApiKeyFormat.wellFormed(key)).isTrue();
        assertThat(mvc.perform(get("/account/llm/keys").cookie(site)).andReturn().getResponse().getContentAsString())
                .doesNotContain(key).contains(key.substring(0, 8));
        assertThat(emails(email, "LLM_KEY_CREATED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_api_key WHERE key_hash = sha256(convert_to(?, 'UTF8'))",
                Integer.class, key)).isEqualTo(1);

        // the router: authenticated (no route yet → 404), OpenAI errors otherwise
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key)).andExpect(status().isNotFound());
        mvc.perform(get("/llm/v1/models")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("invalid_api_key"))
                .andExpect(header().string("x-should-retry", "false"));
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key.substring(0, key.length() - 1) + "x"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/llm/v1/models?api_key=" + key)).andExpect(status().isBadRequest());

        // the role goes: keys kept but refused; it comes back: accepted again
        String right = jdbc.queryForObject("SELECT id::text FROM entitlement WHERE user_id = ? AND ended_at IS NULL",
                String.class, user);
        mvc.perform(delete("/admin/users/" + user + "/entitlements/" + right).cookie(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("llm_access_required"));
        mvc.perform(postJson("/admin/users/" + user + "/entitlements",
                "{\"productCode\":\"ia-offert\",\"reason\":\"retour\"}").cookie(admin)).andExpect(status().isCreated());
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key)).andExpect(status().isNotFound());

        // revoked: refused at once
        mvc.perform(delete("/account/llm/keys/" + keyId).cookie(site).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key)).andExpect(status().isUnauthorized());
    }

    @Test
    void theDeviceGetsItsOwnKeyRotatesItAndLosesItWithTheDevice() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String email = uniqueEmail();
        UUID user = routerAccount(email, admin);
        BackupDevice d = new BackupDevice(issuer, grants, user, "USER", "LLM_ROUTER");

        mvc.perform(d.call(HttpMethod.GET, "/desktop/llm/v1/config", LLM, "llm:keys")).andExpect(status().isOk())
                .andExpect(jsonPath("$.baseUrl").value("https://api.test/llm/v1"))
                .andExpect(jsonPath("$.defaultModel").value("auto"));
        mvc.perform(d.call(HttpMethod.GET, "/desktop/llm/v1/key", LLM, "llm:keys")).andExpect(status().isOk())
                .andExpect(jsonPath("$.exists").value(false));
        MvcResult first = mvc.perform(d.call(HttpMethod.POST, "/desktop/llm/v1/key", LLM, "llm:keys"))
                .andExpect(status().isCreated()).andReturn();
        String key1 = JsonPath.read(first.getResponse().getContentAsString(), "$.key");
        MvcResult second = mvc.perform(d.call(HttpMethod.POST, "/desktop/llm/v1/key", LLM, "llm:keys"))
                .andExpect(status().isCreated()).andReturn();
        String key2 = JsonPath.read(second.getResponse().getContentAsString(), "$.key");
        // rotation: the old key still works for the overlap, it expires within a day
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key1)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("""
                SELECT expires_at < now() + interval '25 hours' FROM llm_api_key
                WHERE key_hash = sha256(convert_to(?, 'UTF8'))""", Boolean.class, key1)).isTrue();
        // a token for another resource is not a token for the router
        mvc.perform(d.call(HttpMethod.POST, "/desktop/llm/v1/key", "https://api.alex-app.fr/account", "account:billing"))
                .andExpect(status().isUnauthorized());
        // the device is revoked: its keys go with it
        grants.revoke(d.grantId, "USER", Instant.now());
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key2)).andExpect(status().isUnauthorized());
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key1)).andExpect(status().isUnauthorized());
    }

    @Test
    void theAdminOffersTheAiInOneAction() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String email = uniqueEmail();
        registeredUser(email);
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        String until = Instant.now().plusSeconds(86_400 * 30).toString();
        mvc.perform(postJson("/admin/users/" + user + "/llm-offer",
                "{\"monthlyBudgetMicroEur\":10000000,\"validUntil\":\"" + until + "\",\"reason\":\"confrère\"}").cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.monthlyBudgetMicroEur").value(10000000));
        assertThat(jdbc.queryForObject("SELECT 'LLM_ROUTER' = ANY (roles) FROM app_user WHERE id = ?", Boolean.class, user))
                .isTrue();
        assertThat(emails(email, "LLM_OFFER_GRANTED")).isEqualTo(1);
        mvc.perform(postJson("/admin/users/" + user + "/llm-offer",
                "{\"monthlyBudgetMicroEur\":1,\"validUntil\":\"" + until + "\",\"reason\":\"x\"}").cookie(admin))
                .andExpect(status().isConflict());
        mvc.perform(get("/admin/llm/offers").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.email == '" + email + "')].monthlyBudgetMicroEur").value(10000000));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/admin/users/" + user + "/llm-offer")
                .cookie(admin).with(csrf()).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"monthlyBudgetMicroEur\":5000000}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.monthlyBudgetMicroEur").value(5000000));
        mvc.perform(delete("/admin/users/" + user + "/llm-offer").cookie(admin).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT 'LLM_ROUTER' = ANY (roles) FROM app_user WHERE id = ?", Boolean.class, user))
                .isFalse();
    }
}
