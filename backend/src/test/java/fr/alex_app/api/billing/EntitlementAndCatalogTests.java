package fr.alex_app.api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

/** CONCEPTION-facturation.md §F2, §F4, §F18 "Catalogue", "Droits". */
class EntitlementAndCatalogTests extends IntegrationTest {

    private UUID id(String email) {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
    }

    private String roles(UUID user) {
        return jdbc.queryForObject("SELECT array_to_string(roles, ',') FROM app_user WHERE id = ?", String.class, user);
    }

    private UUID device(UUID user) {
        return jdbc.queryForObject("""
                INSERT INTO oauth_grant (user_id, client_id, device_name, dpop_jkt, resources, scopes, expires_at)
                VALUES (?, 'alex-desktop', 'Poste', 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA',
                        '{https://ocr.alex-app.fr}', '{ocr:convert}', now() + interval '30 days') RETURNING id""",
                UUID.class, user);
    }

    private boolean revoked(UUID grant) {
        return jdbc.queryForObject("SELECT revoked_at IS NOT NULL FROM oauth_grant WHERE id = ?", Boolean.class, grant);
    }

    @Test
    void anAdminGrantGivesTheRolesItsEndRemovesThemWithTheirOwnPolicy() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String email = uniqueEmail();
        registeredUser(email);
        UUID user = id(email);
        UUID grant = device(user);

        // the AI only: LLM_ROUTER, devices kept when it goes
        MvcResult granted = mvc.perform(postJson("/admin/users/" + user + "/entitlements",
                "{\"productCode\":\"ia-offert\",\"reason\":\"essai\"}").cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].role").value("LLM_ROUTER")).andReturn();
        assertThat(roles(user)).contains("LLM_ROUTER");
        String right = JsonPath.read(granted.getResponse().getContentAsString(), "$[0].id");
        mvc.perform(delete("/admin/users/" + user + "/entitlements/" + right).cookie(admin).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(roles(user)).doesNotContain("LLM_ROUTER");
        assertThat(revoked(grant)).isFalse();
        assertThat(emails(email, "LLM_ACCESS_ENDED")).isEqualTo(1);

        // CUSTOMER: devices revoked when it goes, as before
        MvcResult customer = mvc.perform(postJson("/admin/users/" + user + "/entitlements",
                "{\"productCode\":\"cabinet-historique\",\"reason\":\"client historique\"}").cookie(admin))
                .andExpect(status().isCreated()).andReturn();
        assertThat(roles(user)).contains("CUSTOMER");
        mvc.perform(delete("/admin/users/" + user + "/entitlements/"
                + JsonPath.read(customer.getResponse().getContentAsString(), "$[0].id")).cookie(admin).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(roles(user)).doesNotContain("CUSTOMER");
        assertThat(revoked(grant)).isTrue();
    }

    @Test
    void managedRolesCannotBeSetByHandAndRightsExpire() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String email = uniqueEmail();
        registeredUser(email);
        UUID user = id(email);
        mvc.perform(put("/admin/users/" + user + "/roles").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"LLM_ROUTER\"]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].code").value("MANAGED_ROLE"));
        mvc.perform(postJson("/admin/users/" + user + "/entitlements",
                "{\"productCode\":\"ia-offert\",\"reason\":\"x\",\"validUntil\":\"2000-01-01T00:00:00Z\"}").cookie(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(postJson("/admin/users/" + user + "/entitlements",
                "{\"productCode\":\"ia-offert\",\"reason\":\"x\",\"validUntil\":\""
                        + Instant.now().plus(1, ChronoUnit.DAYS) + "\"}").cookie(admin))
                .andExpect(status().isCreated());
        assertThat(roles(user)).contains("LLM_ROUTER");
        jdbc.update("UPDATE entitlement SET valid_until = now() - interval '1 minute' WHERE user_id = ?", user);
        expire();
        assertThat(roles(user)).doesNotContain("LLM_ROUTER");
    }

    @org.springframework.beans.factory.annotation.Autowired
    fr.alex_app.api.billing.entitlement.EntitlementService service;

    private void expire() {
        service.expireDue();
    }

    @Test
    void theCatalogueIsValidatedAndShownWithoutInternals() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String code = "test-" + UUID.randomUUID().toString().substring(0, 6);
        mvc.perform(postJson("/admin/billing/products", """
                {"code":"%s","displayName":"X","kind":"SUBSCRIPTION","family":"BASE","fulfillments":["NOPE"]}"""
                .formatted(code)).cookie(admin)).andExpect(status().isBadRequest());
        mvc.perform(postJson("/admin/billing/products", """
                {"code":"%s","displayName":"X","kind":"SUBSCRIPTION","family":"BASE","fulfillments":["ROLE","LLM_ALLOWANCE"],
                 "grantsRoles":["LLM_ROUTER"],"config":{"llm_plan":"nope"}}""".formatted(code)).cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("config.llm_plan: no AI plan nope"));
        MvcResult created = mvc.perform(postJson("/admin/billing/products", """
                {"code":"%s","displayName":"Cabinet IA","kind":"SUBSCRIPTION","family":"BASE","tier":2,
                 "fulfillments":["ROLE","LLM_ALLOWANCE"],"grantsRoles":["CUSTOMER","LLM_ROUTER"],
                 "config":{"llm_plan":"offert"},"eligibleRoles":["USER"],"purchasable":true,"active":true,
                 "features":[" OCR ","","Sauvegarde 10 Go"]}"""
                .formatted(code)).cookie(admin)).andExpect(status().isCreated()).andReturn();
        String productId = JsonPath.read(created.getResponse().getContentAsString(), "$.product.id");
        MvcResult priced = mvc.perform(postJson("/admin/billing/products/" + productId + "/prices",
                "{\"amountHtCents\":4900,\"trialDays\":90,\"externalPriceRef\":\"price_secret\",\"active\":true}")
                .cookie(admin)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.prices[0].billingInterval").value("MONTH")).andReturn();
        String priceId = JsonPath.read(priced.getResponse().getContentAsString(), "$.prices[0].id");
        mvc.perform(patch("/admin/billing/prices/" + priceId).cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"amountHtCents\":3900}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_IMMUTABLE"));

        // public: no session, no internal field
        String page = mvc.perform(get("/billing/catalog")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.code == '" + code + "')].prices[0].amountTtcCents").value(5880))
                .andExpect(jsonPath("$[?(@.code == '" + code + "')].prices[0].trialDays").value(90))
                .andExpect(jsonPath("$[?(@.code == '" + code + "')].features[0]").value("OCR"))
                .andExpect(jsonPath("$[?(@.code == '" + code + "')].features[1]").value("Sauvegarde 10 Go"))
                .andReturn().getResponse().getContentAsString();
        assertThat(page).doesNotContain("price_secret").doesNotContain("llm_plan").doesNotContain("LLM_ALLOWANCE");
        Cookie user = registeredUser(uniqueEmail());
        mvc.perform(get("/account/billing/products").cookie(user)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.product.code == '" + code + "')].eligible").value(true))
                .andExpect(jsonPath("$[?(@.product.code == '" + code + "')].product.features[1]").value("Sauvegarde 10 Go"));
        // at most 8 items
        mvc.perform(patch("/admin/billing/products/" + productId).cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"features\":[\"1\",\"2\",\"3\",\"4\",\"5\",\"6\",\"7\",\"8\",\"9\"]}"))
                .andExpect(status().isBadRequest());
    }
}
