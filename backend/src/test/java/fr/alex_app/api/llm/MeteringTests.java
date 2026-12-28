package fr.alex_app.api.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.llm.metering.LlmRetentionJob;
import fr.alex_app.api.llm.metering.UsageMeter;
import jakarta.servlet.http.Cookie;

/** CONCEPTION-model-router.md §7, §8.3, §9.3, §10, §13, §17 "Intégration". */
class MeteringTests extends IntegrationTest {

    static FakeProvider fake;

    @Autowired
    UsageMeter meter;

    @Autowired
    LlmRetentionJob retention;

    Cookie admin;
    Cookie site;
    UUID user;
    String email;
    String key;
    String route;

    @BeforeAll
    static void start() throws Exception {
        fake = new FakeProvider();
    }

    @AfterAll
    static void stop() {
        fake.close();
    }

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("UPDATE llm_model SET enabled = false");
        admin = adminSession(uniqueEmail());
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String provider = JsonPath.read(mvc.perform(postJson("/admin/llm/providers", """
                {"code":"m-%s","displayName":"M","legalEntity":"Fake SAS","country":"FR","region":"EU","baseUrl":"%s"}"""
                .formatted(suffix, fake.baseUrl())).cookie(admin)).andReturn().getResponse().getContentAsString(),
                "$.provider.id");
        fake.acceptedKeys.add("sk-m-" + suffix);
        mvc.perform(postJson("/admin/llm/providers/" + provider + "/keys", "{\"label\":\"k\",\"secret\":\"sk-m-" + suffix + "\"}")
                .cookie(admin));
        mvc.perform(patch("/admin/llm/providers/" + provider).cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"));
        route = "m-" + suffix;
        // 2 € / 6 € per Mtok, ×1.30; at most 10 output tokens
        mvc.perform(postJson("/admin/llm/models", """
                {"routeId":"%s","displayName":"M","providerId":"%s","upstreamModel":"fake-large","maxOutputTokens":10,
                 "contextWindow":32000,"costInput":2000000,"costCachedInput":500000,"costOutput":6000000,"enabled":true}"""
                .formatted(route, provider)).cookie(admin)).andExpect(status().isCreated());
        email = uniqueEmail();
        registeredUser(email);
        user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        offer(1_000_000);
        jdbc.update("UPDATE llm_plan SET eu_only = true, requests_per_minute = 1000, concurrent_streams = 50 WHERE code = 'offert'");
        site = session(mvc.perform(postJson("/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn());
        key = JsonPath.read(mvc.perform(postJson("/account/llm/keys", "{\"name\":\"t\"}").cookie(site)).andReturn()
                .getResponse().getContentAsString(), "$.key");
        usage(10, 2);
    }

    private void offer(long budget) throws Exception {
        mvc.perform(postJson("/admin/users/" + user + "/llm-offer", "{\"monthlyBudgetMicroEur\":" + budget
                + ",\"validUntil\":\"" + Instant.now().plusSeconds(86_400 * 30) + "\",\"reason\":\"test\"}").cookie(admin))
                .andExpect(status().isCreated());
    }

    private void budget(long micro) {
        jdbc.update("UPDATE llm_user_limit SET monthly_budget_micro_eur = ? WHERE user_id = ?", micro, user);
        jdbc.update("UPDATE llm_usage_period SET allowance_micro_eur = ? WHERE user_id = ?", micro, user);
    }

    private void usage(int prompt, int completion) {
        fake.chat = body -> FakeProvider.Script.json(200, """
                {"id":"c","object":"chat.completion","model":"fake-large","choices":[{"index":0,
                "message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":%d,"completion_tokens":%d,"total_tokens":%d}}""".formatted(prompt, completion,
                prompt + completion));
    }

    private MockHttpServletRequestBuilder chat(String apiKey) {
        return post("/llm/v1/chat/completions").header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON).content("{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}");
    }

    private Map<String, Object> period() {
        return jdbc.queryForMap("SELECT * FROM llm_usage_period WHERE user_id = ?", user);
    }

    @Test
    void aRequestIsReservedThenDebitedAtItsRealPrice() throws Exception {
        String requestId = mvc.perform(chat(key)).andExpect(status().isOk()).andReturn().getResponse()
                .getHeader("x-request-id");
        // 10 × 2 + 2 × 6 = 32 micro-euros of purchase, ×1.30 = 41.6 → 42 billed
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM llm_usage WHERE id = ?::uuid", requestId);
        assertThat(row).containsEntry("status", "DONE").containsEntry("cost_micro_eur", 32L)
                .containsEntry("billed_micro_eur", 42L).containsEntry("input_tokens", 10L).containsEntry("route_id", route)
                .containsEntry("region", "EU").containsEntry("margin_bp", 13000);
        Map<String, Object> p = period();
        assertThat(p).containsEntry("spent_micro_eur", 42L).containsEntry("allowance_spent_micro_eur", 42L)
                .containsEntry("reserved_micro_eur", 0L).containsEntry("requests", 1);
        mvc.perform(get("/llm/v1/usage").header("Authorization", "Bearer " + key)).andExpect(status().isOk())
                .andExpect(jsonPath("$.allowance.budget_micro_eur").value(1_000_000))
                .andExpect(jsonPath("$.allowance.spent_micro_eur").value(42))
                .andExpect(jsonPath("$.remaining_micro_eur").value(999_958))
                .andExpect(jsonPath("$.by_model[0].model").value(route));
        mvc.perform(get("/account/llm/usage").cookie(site)).andExpect(status().isOk())
                .andExpect(jsonPath("$.periods[0].spent_micro_eur").value(42))
                .andExpect(jsonPath("$.by_key[0].spent_micro_eur").value(42))
                .andExpect(jsonPath("$.by_day[0].model").value(route))
                .andExpect(jsonPath("$.by_day[0].spent_micro_eur").value(42))
                .andExpect(jsonPath("$.alerts_opt_out").value(false))
                .andExpect(jsonPath("$.alert_thresholds").isArray());
        // what to copy into Copilot: the route, its region and the client's price; never a purchase price
        String config = mvc.perform(get("/account/llm/config").cookie(site)).andExpect(status().isOk())
                .andExpect(jsonPath("$.access").value(true))
                .andExpect(jsonPath("$.defaultModel").value("auto"))
                .andExpect(jsonPath("$.recommendedModel").value(route))
                .andExpect(jsonPath("$.baseUrl").value(org.hamcrest.Matchers.endsWith("/llm/v1")))
                .andExpect(jsonPath("$.models[0].regionLabel").value("Europe"))
                .andExpect(jsonPath("$.models[0].priceEurPerMtok.output").isNumber())
                .andReturn().getResponse().getContentAsString();
        assertThat(config).doesNotContain("cost").doesNotContain("margin").doesNotContain("fake-large");
        Cookie noAi = registeredUser(uniqueEmail());
        mvc.perform(get("/account/llm/config").cookie(noAi)).andExpect(status().isOk())
                .andExpect(jsonPath("$.access").value(false)).andExpect(jsonPath("$.models.length()").value(0));
        mvc.perform(get("/account/llm/requests").cookie(site)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].billed_micro_eur").value(42)).andExpect(jsonPath("$[0].cost_micro_eur").doesNotExist());
        assertThat(mvc.perform(get("/account/llm/usage.csv").cookie(site)).andReturn().getResponse().getContentAsString())
                .contains(route).contains("0,00");
        mvc.perform(get("/admin/llm/dashboard").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.requests").isNumber());
        mvc.perform(get("/admin/llm/usage").param("groupBy", "user").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.key == '" + email + "')].margin_micro_eur").value(10));
    }

    @Test
    void thresholdsAreEmailedOnceAndAnEmptyAllowanceRefuses() throws Exception {
        // reservation: about 24 input tokens × 2 + 10 × 6, ×1.30 ≈ 141; debit: 50 × 2 + 10 × 6 = 160 → 208 billed
        budget(250);
        usage(50, 10);
        mvc.perform(chat(key)).andExpect(status().isOk());
        assertThat(emails(email, "LLM_BUDGET_THRESHOLD")).isEqualTo(1);
        assertThat(period()).containsEntry("allowance_spent_micro_eur", 208L);
        mvc.perform(chat(key)).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("insufficient_quota"))
                .andExpect(header().string("x-should-retry", "false"));
        mvc.perform(chat(key)).andExpect(status().isTooManyRequests());
        assertThat(emails(email, "LLM_BUDGET_REACHED")).isEqualTo(1);
        assertThat(period()).containsEntry("reserved_micro_eur", 0L);
    }

    @Test
    void aKeyHasItsOwnBudgetAndAccountsTheirLimits() throws Exception {
        String small = JsonPath.read(mvc.perform(postJson("/account/llm/keys",
                "{\"name\":\"poste\",\"monthlyBudgetMicroEur\":100}").cookie(site)).andReturn().getResponse()
                .getContentAsString(), "$.key");
        mvc.perform(chat(small)).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.message").value(org.hamcrest.Matchers.containsString("key")));
        mvc.perform(chat(key)).andExpect(status().isOk());

        mvc.perform(put("/admin/users/" + user + "/llm-limits").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyBudgetMicroEur\":1000000,\"requestsPerMinute\":1}"))
                .andExpect(status().isOk());
        // two requests already this minute: the third is over 1 per minute
        mvc.perform(chat(key)).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("rate_limit_exceeded"))
                .andExpect(header().string("x-should-retry", "true")).andExpect(header().exists("Retry-After"));
        mvc.perform(put("/admin/users/" + user + "/llm-limits").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"suspended\":true}")).andExpect(status().isOk());
        mvc.perform(chat(key)).andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("account_suspended"));
    }

    @Test
    void anUnsettledRequestIsSweptAtItsReservation() throws Exception {
        mvc.perform(chat(key)).andExpect(status().isOk());
        Instant periodStart = ((java.sql.Timestamp) period().get("period_start")).toInstant();
        UUID stale = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO llm_usage (id, user_id, period_start, status, stream, reserved_micro_eur, created_at)
                VALUES (?, ?, ?, 'PENDING', true, 500, now() - interval '20 minutes')""", stale, user,
                java.sql.Timestamp.from(periodStart));
        jdbc.update("UPDATE llm_usage_period SET reserved_micro_eur = reserved_micro_eur + 500 WHERE user_id = ?", user);
        meter.sweep();
        assertThat(jdbc.queryForMap("SELECT status, billed_micro_eur FROM llm_usage WHERE id = ?", stale))
                .containsEntry("status", "ESTIMATED").containsEntry("billed_micro_eur", 500L);
        assertThat(period()).containsEntry("reserved_micro_eur", 0L).containsEntry("spent_micro_eur", 542L);
    }

    @Test
    void theLogIsKeptThreeMonthsForActiveAccountsAndSixAfterTheLastActivity() throws Exception {
        mvc.perform(chat(key)).andExpect(status().isOk());
        Instant periodStart = ((java.sql.Timestamp) period().get("period_start")).toInstant();
        // active account: a row of 4 months ago goes, a row of 2 months ago stays
        insertRow(user, periodStart, "4 months");
        insertRow(user, periodStart, "2 months");
        // inactive account (last activity 5 months ago): its rows stay; 7 months ago: they go
        String other = uniqueEmail();
        registeredUser(other);
        UUID quiet = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, other);
        jdbc.update("UPDATE app_user SET last_login_at = now() - interval '5 months' WHERE id = ?", quiet);
        insertRow(quiet, periodStart, "5 months");
        String gone = uniqueEmail();
        registeredUser(gone);
        UUID left = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, gone);
        jdbc.update("UPDATE app_user SET last_login_at = now() - interval '7 months' WHERE id = ?", left);
        insertRow(left, periodStart, "7 months");
        retention.purge();
        assertThat(count(user)).isEqualTo(2);
        assertThat(count(quiet)).isEqualTo(1);
        assertThat(count(left)).isZero();
    }

    private void insertRow(UUID who, Instant periodStart, String age) {
        jdbc.update("""
                INSERT INTO llm_usage (id, user_id, period_start, status, stream, reserved_micro_eur, created_at)
                VALUES (gen_random_uuid(), ?, ?, 'DONE', false, 0, now() - CAST(? AS interval))""", who,
                java.sql.Timestamp.from(periodStart), age);
    }

    private int count(UUID who) {
        return jdbc.queryForObject("SELECT count(*) FROM llm_usage WHERE user_id = ?", Integer.class, who);
    }
}
