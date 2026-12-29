package fr.alex_app.api.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.llm.credits.CreditService;
import jakarta.servlet.http.Cookie;

/**
 * CONCEPTION-model-router.md §20, §8.3 (wallet), §10.1 (alerts with a wallet), §17 "Crédits IA": the AI
 * subscription's periods (trial plan, then the paid plan), top-ups paid with the fake payment provider, consumption
 * included credits first then lots by expiry, refunds, disputes, gestures, expiry, the ledger.
 */
class CreditsTests extends IntegrationTest {

    static FakeProvider upstream;

    @Autowired
    fr.alex_app.api.billing.payments.Payments channels;

    fr.alex_app.api.billing.payments.FakeProvider payments;

    @org.junit.jupiter.api.BeforeEach
    void liveFake() {
        payments = (fr.alex_app.api.billing.payments.FakeProvider) channels.live().orElseThrow();
    }

    @Autowired
    CreditService credits;

    Cookie admin;
    String route;
    String plan;
    String trialPlan;
    UUID offer3Price;
    UUID topUpPrice;
    UUID restrictedTopUpPrice;

    @BeforeAll
    static void start() throws Exception {
        upstream = new FakeProvider();
    }

    @AfterAll
    static void stop() {
        upstream.close();
    }

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("UPDATE llm_model SET enabled = false");
        admin = adminSession(uniqueEmail());
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String provider = JsonPath.read(mvc.perform(postJson("/admin/llm/providers", """
                {"code":"c-%s","displayName":"C","legalEntity":"Fake SAS","country":"FR","region":"EU","baseUrl":"%s"}"""
                .formatted(suffix, upstream.baseUrl())).cookie(admin)).andReturn().getResponse().getContentAsString(),
                "$.provider.id");
        upstream.acceptedKeys.add("sk-c-" + suffix);
        mvc.perform(postJson("/admin/llm/providers/" + provider + "/keys", "{\"label\":\"k\",\"secret\":\"sk-c-" + suffix + "\"}")
                .cookie(admin));
        mvc.perform(patch("/admin/llm/providers/" + provider).cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"));
        route = "c-" + suffix;
        mvc.perform(postJson("/admin/llm/models", """
                {"routeId":"%s","displayName":"C","providerId":"%s","upstreamModel":"fake-large","maxOutputTokens":10,
                 "contextWindow":32000,"costInput":2000000,"costCachedInput":500000,"costOutput":6000000,"enabled":true}"""
                .formatted(route, provider)).cookie(admin)).andExpect(status().isCreated());
        upstream.chat = body -> FakeProvider.Script.json(200, """
                {"id":"c","object":"chat.completion","model":"fake-large","choices":[{"index":0,
                "message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":10,"completion_tokens":2,"total_tokens":12}}""");
        jdbc.update("UPDATE llm_plan SET requests_per_minute = 1000, concurrent_streams = 50 WHERE code = 'offert'");

        plan = "essentiel-" + suffix;
        trialPlan = "essai-" + suffix;
        plan(plan, 20_000_000);
        plan(trialPlan, 5_000_000);
        if (jdbc.queryForObject("SELECT count(*) FROM billing_seller", Integer.class) == 0) {
            jdbc.update("""
                    INSERT INTO billing_seller (valid_from, legal_name, legal_form, address, siren, vat_number, vat_regime,
                        late_payment_terms, contact_email)
                    VALUES (now() - interval '1 day', 'alex-app SAS', 'SAS', '1 rue du Test\n75001 Paris', '732829320',
                        'FR44732829320', 'STANDARD', 'Pénalités : 3 fois le taux légal ; 40 €.', 'f@alex-app.fr')""");
        }
        String family = "C" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        UUID offer3 = product("ia", "SUBSCRIPTION", family, "{ROLE,LLM_ALLOWANCE}", "{CUSTOMER,LLM_ROUTER}",
                "{\"llm_plan\":\"" + plan + "\",\"trial_llm_plan\":\"" + trialPlan + "\"}", "{USER}");
        offer3Price = price(offer3, 4900, "MONTH", 90);
        UUID topUp = product("credits", "ONE_OFF", "LLM_CREDITS", "{LLM_CREDITS}", "{}",
                "{\"credits_micro_eur\":50000000,\"validity_days\":365}", "{LLM_ROUTER}");
        topUpPrice = price(topUp, 5000, "NONE", 0);
        UUID restricted = product("credits-pro", "ONE_OFF", "LLM_CREDITS", "{LLM_CREDITS}", "{}",
                "{\"credits_micro_eur\":1000000,\"allowed_llm_plans\":[\"nope\"]}", "{LLM_ROUTER}");
        restrictedTopUpPrice = price(restricted, 100, "NONE", 0);
    }

    private void plan(String code, long budget) {
        jdbc.update("""
                INSERT INTO llm_plan (code, display_name, monthly_budget_micro_eur, requests_per_minute, concurrent_streams,
                    max_request_bytes, eu_only)
                VALUES (?, ?, ?, 1000, 50, 1000000, false)""", code, code, budget);
    }

    private UUID product(String prefix, String kind, String family, String fulfillments, String roles, String config,
            String eligible) {
        return jdbc.queryForObject("""
                INSERT INTO billing_product (code, display_name, kind, family, tier, fulfillments, grants_roles, config,
                    eligible_roles, purchasable, active)
                VALUES (?, ?, ?, ?, 2, ?::text[], ?::text[], ?::jsonb, ?::text[], true, true) RETURNING id""", UUID.class,
                prefix + "-" + UUID.randomUUID().toString().substring(0, 8), "Offre " + prefix, kind, family, fulfillments,
                roles, config, eligible);
    }

    private UUID price(UUID product, int ht, String interval, int trialDays) {
        return jdbc.queryForObject("""
                INSERT INTO billing_price (product_id, amount_ht_cents, billing_interval, trial_days, active)
                VALUES (?, ?, ?, ?, true) RETURNING id""", UUID.class, product, ht, interval, trialDays);
    }

    private Cookie customer(String email) throws Exception {
        Cookie c = registeredUser(email);
        mvc.perform(put("/account/billing").cookie(c).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                {"company":"Cabinet IA","address":{"line1":"3 rue","postalCode":"75005","city":"Paris"},"siren":"%s"}""".formatted(siren())))
                .andExpect(status().isOk());
        return c;
    }

    private static String siren() {
        int[] d = new int[9];
        for (int i = 0; i < 8; i++) {
            d[i] = java.util.concurrent.ThreadLocalRandom.current().nextInt(10);
        }
        for (int c = 0; c < 10; c++) {
            d[8] = c;
            int sum = 0;
            for (int i = 0; i < 9; i++) {
                int v = d[i] * (i % 2 == 1 ? 2 : 1);
                sum += v > 9 ? v - 9 : v;
            }
            if (sum % 10 == 0) {
                break;
            }
        }
        StringBuilder s = new StringBuilder();
        for (int v : d) {
            s.append(v);
        }
        return s.toString();
    }

    private UUID id(String email) {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
    }

    private String key(Cookie site) throws Exception {
        return JsonPath.read(mvc.perform(postJson("/account/llm/keys", "{\"name\":\"t\"}").cookie(site)).andReturn()
                .getResponse().getContentAsString(), "$.key");
    }

    private MockHttpServletRequestBuilder chat(String apiKey) {
        return post("/llm/v1/chat/completions").header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"model\":\"" + route + "\",\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}");
    }

    private MvcResult buy(Cookie c, UUID price) throws Exception {
        MvcResult r = mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + price + "\"}").cookie(c))
                .andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        String url = JsonPath.read(r.getResponse().getContentAsString(), "$.checkoutUrl");
        payments.checkoutAction(url.substring(url.lastIndexOf('/') + 1), "pay");
        return r;
    }

    private long available(UUID user) {
        return jdbc.queryForObject("SELECT available_micro_eur FROM llm_wallet WHERE user_id = ?", Long.class, user);
    }

    private void offer(UUID user, long budget) throws Exception {
        mvc.perform(postJson("/admin/users/" + user + "/llm-offer", "{\"monthlyBudgetMicroEur\":" + budget
                + ",\"validUntil\":\"" + Instant.now().plusSeconds(86_400 * 30) + "\",\"reason\":\"test\"}").cookie(admin))
                .andExpect(status().isCreated());
    }

    // ------------------------------------------------------------------

    @Test
    void aTestersTopUpSaysItIsATest() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email);
        UUID user = id(email);
        jdbc.update("UPDATE app_user SET roles = array_append(roles, 'BILLING_TESTER') WHERE id = ?", user);
        offer(user, 20_000_000);
        MvcResult r = mvc.perform(postJson("/account/billing/checkout",
                "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + topUpPrice + "\"}").cookie(c)).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        String url = JsonPath.read(r.getResponse().getContentAsString(), "$.checkoutUrl");
        ((fr.alex_app.api.billing.payments.FakeProvider) channels.test().orElseThrow())
                .checkoutAction(url.substring(url.lastIndexOf('/') + 1), "pay");
        assertThat(jdbc.queryForObject(
                "SELECT params->>'testMode' FROM email_outbox WHERE template = 'LLM_CREDITS_ADDED' AND user_id = ?",
                String.class, user)).isEqualTo("1");
    }

    @Test
    void theAiSubscriptionOpensItsTrialPeriodThenThePaidOne() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email);
        UUID user = id(email);
        MvcResult r = mvc.perform(postJson("/account/billing/checkout",
                "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + offer3Price + "\",\"trial\":true}").cookie(c)).andReturn();
        String url = JsonPath.read(r.getResponse().getContentAsString(), "$.checkoutUrl");
        payments.checkoutAction(url.substring(url.lastIndexOf('/') + 1), "pay");
        assertThat(jdbc.queryForObject("""
                SELECT allowance_micro_eur FROM llm_usage_period WHERE user_id = ? AND source = 'SUBSCRIPTION'
                  AND closed_at IS NULL""", Long.class, user)).isEqualTo(5_000_000L);
        String apiKey = key(c);
        mvc.perform(get("/llm/v1/usage").header("Authorization", "Bearer " + apiKey)).andExpect(status().isOk())
                .andExpect(jsonPath("$.allowance.budget_micro_eur").value(5_000_000));
        mvc.perform(chat(apiKey)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("""
                SELECT allowance_spent_micro_eur FROM llm_usage_period WHERE user_id = ? AND closed_at IS NULL""",
                Long.class, user)).isEqualTo(42L);

        String sub = JsonPath.read(r.getResponse().getContentAsString(), "$.subscriptionId");
        String ext = jdbc.queryForObject("SELECT external_id FROM billing_subscription WHERE id = ?::uuid", String.class, sub);
        payments.subscriptionAction(ext, "convert");
        assertThat(jdbc.queryForObject("""
                SELECT allowance_micro_eur FROM llm_usage_period WHERE user_id = ? AND closed_at IS NULL""",
                Long.class, user)).isEqualTo(20_000_000L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_usage_period WHERE user_id = ? AND closed_at IS NOT NULL",
                Integer.class, user)).isEqualTo(1);
        mvc.perform(get("/llm/v1/usage").header("Authorization", "Bearer " + apiKey)).andExpect(status().isOk())
                .andExpect(jsonPath("$.allowance.budget_micro_eur").value(20_000_000))
                .andExpect(jsonPath("$.allowance.spent_micro_eur").value(0));

        // the end: the period closes, the AI goes
        payments.subscriptionAction(ext, "cancel");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_usage_period WHERE user_id = ? AND closed_at IS NULL",
                Integer.class, user)).isZero();
        mvc.perform(chat(apiKey)).andExpect(status().is4xxClientError());
    }

    @Test
    void aTopUpIsSpentAfterTheIncludedCreditsThenAlertsTell() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email);
        UUID user = id(email);
        mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + topUpPrice + "\"}").cookie(c))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ELIGIBLE"));
        offer(user, 50);
        Cookie site = session(mvc.perform(postJson("/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn());
        mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + restrictedTopUpPrice + "\"}").cookie(site))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOP_UP_NOT_ALLOWED"));
        buy(site, topUpPrice);
        assertThat(available(user)).isEqualTo(50_000_000L);
        assertThat(emails(email, "LLM_CREDITS_ADDED")).isEqualTo(1);
        mvc.perform(get("/account/llm/wallet").cookie(site)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lots[0].source").value("PURCHASE"))
                .andExpect(jsonPath("$.lots[0].remaining_micro_eur").value(50_000_000))
                .andExpect(jsonPath("$.movements[0].kind").value("GRANT"));

        String apiKey = key(site);
        mvc.perform(chat(apiKey)).andExpect(status().isOk()); // 42 of the 50 included
        assertThat(available(user)).isEqualTo(50_000_000L);
        mvc.perform(chat(apiKey)).andExpect(status().isOk()); // 8 included, 34 from the lot
        assertThat(available(user)).isEqualTo(50_000_000L - 34);
        assertThat(jdbc.queryForObject("""
                SELECT sum(amount_micro_eur) FROM llm_credit_movement WHERE user_id = ? AND kind = 'CONSUME'""",
                Long.class, user)).isEqualTo(-34L);
        assertThat(jdbc.queryForObject("SELECT wallet_spent_micro_eur FROM llm_usage WHERE user_id = ? ORDER BY created_at DESC LIMIT 1",
                Long.class, user)).isEqualTo(34L);
        assertThat(emails(email, "LLM_ALLOWANCE_USED")).isEqualTo(1);
        assertThat(emails(email, "LLM_BUDGET_REACHED")).isZero();
        mvc.perform(get("/llm/v1/usage").header("Authorization", "Bearer " + apiKey)).andExpect(status().isOk())
                .andExpect(jsonPath("$.wallet.spendable_micro_eur").value(50_000_000 - 34))
                .andExpect(jsonPath("$.remaining_micro_eur").value(50_000_000 - 34));
        assertThat(credits.check()).isEmpty();
    }

    @Test
    void refundsDisputesAndANegativeWalletBlock() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email);
        UUID user = id(email);
        offer(user, 0);
        Cookie site = session(mvc.perform(postJson("/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn());
        String order = JsonPath.read(buy(site, topUpPrice).getResponse().getContentAsString(), "$.orderId");
        String apiKey = key(site);
        mvc.perform(chat(apiKey)).andExpect(status().isOk()); // on the wallet only
        assertThat(available(user)).isEqualTo(50_000_000L - 42);

        // a dispute freezes the lot: nothing to spend
        String payment = jdbc.queryForObject("SELECT external_payment_id FROM billing_order WHERE id = ?::uuid",
                String.class, order);
        payments.paymentAction(payment, "dispute-open");
        mvc.perform(chat(apiKey)).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("insufficient_quota"));
        payments.paymentAction(payment, "dispute-won");
        mvc.perform(chat(apiKey)).andExpect(status().isOk());

        // half refunded: half the credits taken back
        mvc.perform(postJson("/admin/billing/orders/" + order + "/refund", "{\"amountCents\":3000,\"reason\":\"moitié\"}")
                .cookie(admin)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("""
                SELECT sum(amount_micro_eur) FROM llm_credit_movement WHERE user_id = ? AND kind = 'REFUND'""",
                Long.class, user)).isEqualTo(-25_000_000L);
        // the rest refunded with force: beyond what remains, the wallet goes negative and blocks
        mvc.perform(postJson("/admin/billing/orders/" + order + "/refund", "{\"reason\":\"tout\",\"force\":true}")
                .cookie(admin)).andExpect(status().isOk());
        assertThat(available(user)).isNegative();
        mvc.perform(chat(apiKey)).andExpect(status().isTooManyRequests());
        assertThat(credits.check()).isEmpty();

        // repaid by an admin: no more debt, no more credits either
        long debt = -available(user);
        mvc.perform(postJson("/admin/users/" + user + "/llm-credits/adjust",
                "{\"amountMicroEur\":" + (debt + 1) + ",\"reason\":\"trop\"}").cookie(admin)).andExpect(status().isBadRequest());
        mvc.perform(postJson("/admin/users/" + user + "/llm-credits/adjust",
                "{\"amountMicroEur\":" + debt + ",\"reason\":\"geste\"}").cookie(admin)).andExpect(status().isOk());
        assertThat(available(user)).isZero();
    }

    @Test
    void gesturesExpiryAndTheLedgerStayConsistent() throws Exception {
        String email = uniqueEmail();
        registeredUser(email);
        UUID user = id(email);
        mvc.perform(postJson("/admin/users/" + user + "/llm-credits", "{\"amountMicroEur\":3000000}").cookie(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(postJson("/admin/users/" + user + "/llm-credits",
                "{\"amountMicroEur\":3000000,\"reason\":\"compensation incident\",\"source\":\"COMPENSATION\",\"validityDays\":20}")
                .cookie(admin)).andExpect(status().isCreated());
        mvc.perform(postJson("/admin/users/" + user + "/llm-credits",
                "{\"amountMicroEur\":2000000,\"reason\":\"geste\"}").cookie(admin)).andExpect(status().isCreated());
        assertThat(available(user)).isEqualTo(5_000_000L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_event WHERE action = 'LLM_CREDITS_GRANTED' AND target = ?",
                Integer.class, "user:" + user)).isEqualTo(2);
        // an adjustment takes from the lot expiring first
        mvc.perform(postJson("/admin/users/" + user + "/llm-credits/adjust",
                "{\"amountMicroEur\":-1000000,\"reason\":\"erreur\"}").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.available_micro_eur").value(4_000_000));
        assertThat(jdbc.queryForObject("SELECT remaining_micro_eur FROM llm_credit_lot WHERE user_id = ? AND source = 'COMPENSATION'",
                Long.class, user)).isEqualTo(2_000_000L);

        // the notice 30 days before (once), then the expiry
        credits.expire();
        credits.expire();
        assertThat(emails(email, "LLM_CREDITS_EXPIRING")).isEqualTo(1);
        jdbc.update("UPDATE llm_credit_lot SET expires_at = now() - interval '1 second' WHERE user_id = ? AND source = 'COMPENSATION'",
                user);
        credits.expire();
        assertThat(available(user)).isEqualTo(2_000_000L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_credit_movement WHERE user_id = ? AND kind = 'EXPIRE'",
                Integer.class, user)).isEqualTo(1);
        assertThat(credits.check()).isEmpty();
        mvc.perform(get("/admin/users/" + user + "/llm-wallet").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lots.length()").value(2));
        mvc.perform(get("/admin/llm/credits/liability").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.movements").isArray());
        mvc.perform(get("/admin/llm/credits/check").cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/admin/billing/dashboard").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.deferredRevenueHtCents['llm-credits']").exists());

        // the ledger is append-only
        assertThatThrownBy(() -> jdbc.update("UPDATE llm_credit_movement SET amount_micro_eur = 1 WHERE user_id = ?", user))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM llm_credit_movement WHERE user_id = ?", user))
                .hasMessageContaining("append-only");
        // the account deleted: its wallet goes with it
        jdbc.update("DELETE FROM app_user WHERE id = ?", user);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_credit_movement WHERE user_id = ?", Integer.class, user))
                .isZero();
    }
}
