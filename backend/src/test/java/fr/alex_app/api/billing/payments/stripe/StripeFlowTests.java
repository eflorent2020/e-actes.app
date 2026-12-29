package fr.alex_app.api.billing.payments.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * The Stripe adapter end to end (CONCEPTION-facturation.md §F8, IMPLEMENTATION phase 8) against a local stand-in of
 * Stripe's API: what is sent (forms, API version, idempotency) and Stripe-shaped, Stripe-signed webhooks through
 * the same processing. The run against Stripe's own test mode is DEPLOY.md's procedure (Stripe CLI).
 */
class StripeFlowTests extends IntegrationTest {

    static final String SECRET = "whsec_stripe_test";
    static final HttpServer STRIPE;
    static final List<Map<String, String>> CALLS = new CopyOnWriteArrayList<>();
    static final AtomicInteger IDS = new AtomicInteger();

    static {
        try {
            STRIPE = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        STRIPE.createContext("/", StripeFlowTests::answer);
        STRIPE.start();
    }

    @DynamicPropertySource
    static void stripe(DynamicPropertyRegistry registry) {
        // Stripe on the test channel (the customers below are billing testers); the live channel stays the fake
        registry.add("alex.billing.test.provider", () -> "stripe");
        registry.add("alex.billing.test.secret-key", () -> "rk_test_restricted");
        registry.add("alex.billing.test.webhook-secret", () -> SECRET);
        registry.add("alex.billing.stripe.api-base", () -> "http://127.0.0.1:" + STRIPE.getAddress().getPort());
        registry.add("alex.billing.stripe.webhook-url", () -> "https://api.test/payments/webhook/stripe");
        registry.add("alex.billing.stripe.terms-consent", () -> "true");
    }

    @AfterAll
    static void stop() {
        STRIPE.stop(0);
    }

    /** Stripe's API, just enough: ids, URLs, a subscription with one item, prices, webhook endpoints. */
    static void answer(HttpExchange x) throws IOException {
        String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String path = x.getRequestURI().getPath();
        Map<String, String> call = new LinkedHashMap<>();
        call.put("method", x.getRequestMethod());
        call.put("path", path);
        call.put("body", URLDecoder.decode(body, StandardCharsets.UTF_8));
        call.put("version", String.valueOf(x.getRequestHeaders().getFirst("Stripe-Version")));
        call.put("idempotency", String.valueOf(x.getRequestHeaders().getFirst("Idempotency-Key")));
        call.put("auth", String.valueOf(x.getRequestHeaders().getFirst("Authorization")));
        CALLS.add(call);
        int n = IDS.incrementAndGet();
        String json;
        if (path.equals("/v1/customers")) {
            json = "{\"id\":\"cus_" + n + "\"}";
        } else if (path.equals("/v1/checkout/sessions")) {
            json = "{\"id\":\"cs_" + n + "\",\"url\":\"https://checkout.stripe.test/cs_" + n + "\",\"expires_at\":"
                    + (Instant.now().getEpochSecond() + 3600) + "}";
        } else if (path.startsWith("/v1/subscriptions/") && x.getRequestMethod().equals("GET")) {
            json = """
                    {"id":"%s","schedule":null,"metadata":{"subscription_row":"r"},
                     "items":{"data":[{"id":"si_1","price":{"id":"price_old"},"current_period_start":%d}]}}"""
                    .formatted(path.substring(18), Instant.now().getEpochSecond());
        } else if (path.equals("/v1/subscription_schedules")) {
            json = "{\"id\":\"sub_sched_" + n + "\"}";
        } else if (path.equals("/v1/billing_portal/sessions")) {
            json = "{\"url\":\"https://billing.stripe.test/p_" + n + "\"}";
        } else if (path.startsWith("/v1/prices/")) {
            json = """
                    {"id":"%s","unit_amount":5880,"currency":"eur","recurring":{"interval":"month"},"active":true,"livemode":false}"""
                    .formatted(path.substring(11));
        } else if (path.equals("/v1/webhook_endpoints")) {
            json = """
                    {"data":[{"url":"https://api.test/payments/webhook/stripe-test","status":"enabled","api_version":"%s",
                     "enabled_events":["*"]}]}""".formatted(StripeProvider.API_VERSION);
        } else {
            json = "{\"id\":\"obj_" + n + "\"}";
        }
        byte[] out = json.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(200, out.length);
        try (OutputStream o = x.getResponseBody()) {
            o.write(out);
        }
    }

    UUID offer2Price;
    UUID offer3Price;
    UUID topUpPrice;

    @BeforeEach
    void catalogue() {
        if (jdbc.queryForObject("SELECT count(*) FROM billing_seller", Integer.class) == 0) {
            jdbc.update("""
                    INSERT INTO billing_seller (valid_from, legal_name, legal_form, address, siren, vat_number, vat_regime,
                        late_payment_terms, contact_email)
                    VALUES (now() - interval '1 day', 'alex-app SAS', 'SAS', '1 rue\n75001 Paris', '732829320',
                        'FR44732829320', 'STANDARD', 'Pénalités : 3 fois le taux légal ; 40 €.', 'f@alex-app.fr')""");
        }
        String family = "S" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        UUID offer2 = product("byok", "SUBSCRIPTION", family, 1, "{ROLE}", "{CUSTOMER}");
        offer2Price = price(offer2, 1900, "MONTH", 90, "price_b2");
        UUID offer3 = product("ia", "SUBSCRIPTION", family, 2, "{ROLE}", "{CUSTOMER,LLM_ROUTER}");
        offer3Price = price(offer3, 4900, "MONTH", 90, "price_b3");
        UUID topUp = product("one", "ONE_OFF", "ONEOFF", 1, "{ROLE}", "{FREEBIE}");
        topUpPrice = price(topUp, 5000, "NONE", 0, null);
    }

    private UUID product(String prefix, String kind, String family, int tier, String fulfillments, String roles) {
        return jdbc.queryForObject("""
                INSERT INTO billing_product (code, display_name, kind, family, tier, fulfillments, grants_roles,
                    eligible_roles, purchasable, active)
                VALUES (?, ?, ?, ?, ?, ?::text[], ?::text[], '{USER}', true, true) RETURNING id""", UUID.class,
                prefix + "-" + UUID.randomUUID().toString().substring(0, 8), "Offre " + prefix, kind, family, tier,
                fulfillments, roles);
    }

    private UUID price(UUID product, int ht, String interval, int trialDays, String ref) {
        return jdbc.queryForObject("""
                INSERT INTO billing_price (product_id, amount_ht_cents, billing_interval, trial_days, external_price_ref_test,
                    active)
                VALUES (?, ?, ?, ?, ?, true) RETURNING id""", UUID.class, product, ht, interval, trialDays, ref);
    }

    private Cookie customer(String email) throws Exception {
        Cookie c = registeredUser(email, "USER", "BILLING_TESTER");
        mvc.perform(put("/account/billing").cookie(c).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"company\":\"Cabinet S\",\"address\":{\"line1\":\"4 rue\",\"postalCode\":\"75006\",\"city\":\"Paris\"},\"siren\":\"552100554\"}"))
                .andExpect(status().isOk());
        return c;
    }

    private Map<String, String> last(String path) {
        for (int i = CALLS.size() - 1; i >= 0; i--) {
            if (CALLS.get(i).get("path").equals(path)) {
                return CALLS.get(i);
            }
        }
        throw new AssertionError("no call to " + path);
    }

    /** A Stripe event, signed as Stripe signs it, to our webhook. */
    private String webhook(String type, String object, boolean livemode) throws Exception {
        return webhook(type, object, "{}", livemode);
    }

    private String webhook(String type, String object, String previous, boolean livemode) throws Exception {
        String body = """
                {"id":"evt_%s","object":"event","api_version":"%s","type":"%s","livemode":%s,"data":{"object":%s,
                 "previous_attributes":%s}}"""
                .formatted(UUID.randomUUID(), StripeProvider.API_VERSION, type, livemode, object, previous);
        long t = Instant.now().getEpochSecond();
        MvcResult r = mvc.perform(post("/payments/webhook/stripe-test").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("Stripe-Signature", "t=" + t + ",v1=" + StripeProvider.hmac(SECRET, t + "." + body))).andReturn();
        return r.getResponse().getStatus() + " " + r.getResponse().getContentAsString();
    }

    private String rowStatus(String table, String id) {
        return jdbc.queryForObject("SELECT status FROM " + table + " WHERE id = ?::uuid", String.class, id);
    }

    private String roles(String email) {
        return jdbc.queryForObject("SELECT array_to_string(roles, ',') FROM app_user WHERE email = ?", String.class, email);
    }

    @Test
    void anOrderIsPaidOnStripesSignedEventOnlyThenRefunded() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email);
        MvcResult r = mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + topUpPrice + "\"}").cookie(c))
                .andExpect(status().isCreated()).andReturn();
        String order = JsonPath.read(r.getResponse().getContentAsString(), "$.orderId");
        Map<String, String> session = last("/v1/checkout/sessions");
        assertThat(session.get("version")).isEqualTo(StripeProvider.API_VERSION);
        assertThat(session.get("auth")).isEqualTo("Bearer rk_test_restricted");
        assertThat(session.get("idempotency")).isEqualTo("checkout-" + order);
        assertThat(session.get("body")).contains("mode=payment", "metadata[order_id]=" + order,
                "payment_intent_data[metadata][order_id]=" + order, "line_items[0][price_data][unit_amount]=6000",
                "consent_collection[terms_of_service]=required", "allowed_payment_method_types[0]=card",
                "allowed_payment_method_types[1]=sepa_debit");
        assertThat(last("/v1/customers").get("body")).contains("name=Cabinet S", "metadata[siren]=552100554",
                "address[line1]=4 rue", "address[postal_code]=75006", "address[city]=Paris", "address[country]=FR");

        String paid = """
                {"id":"cs_x","object":"checkout.session","mode":"payment","payment_status":"paid","payment_intent":"pi_%s",
                 "amount_total":6000,"currency":"eur","metadata":{"order_id":"%s"}}""".formatted(order.substring(0, 8), order);
        // forged, or too old: nothing written
        long before = jdbc.queryForObject("SELECT count(*) FROM payment_event", Long.class);
        String forged = "{\"id\":\"evt_forged\",\"type\":\"checkout.session.completed\",\"data\":{\"object\":" + paid + "}}";
        long old = Instant.now().getEpochSecond() - 600;
        mvc.perform(post("/payments/webhook/stripe-test").contentType(MediaType.APPLICATION_JSON).content(forged)
                .header("Stripe-Signature", "t=" + old + ",v1=" + StripeProvider.hmac(SECRET, old + "." + forged)))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/payments/webhook/stripe-test").contentType(MediaType.APPLICATION_JSON).content(forged)
                .header("Stripe-Signature", "t=1,v1=00")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_event", Long.class)).isEqualTo(before);
        // the other mode's event: ignored
        assertThat(webhook("checkout.session.completed", paid, true)).contains("IGNORED");
        assertThat(rowStatus("billing_order", order)).isEqualTo("PENDING_PAYMENT");

        assertThat(webhook("checkout.session.completed", paid, false)).startsWith("200").contains("PROCESSED");
        assertThat(rowStatus("billing_order", order)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice WHERE order_id = ?::uuid", Integer.class, order)).isEqualTo(1);

        Cookie admin = adminSession(uniqueEmail());
        mvc.perform(postJson("/admin/billing/orders/" + order + "/refund", "{\"amountCents\":1000,\"reason\":\"geste\"}")
                .cookie(admin)).andExpect(status().isOk());
        assertThat(last("/v1/refunds").get("body")).contains("payment_intent=pi_" + order.substring(0, 8), "amount=1000");
        assertThat(webhook("charge.refunded", """
                {"id":"ch_1","payment_intent":"pi_%s","amount_refunded":1000,"currency":"eur","metadata":{}}"""
                .formatted(order.substring(0, 8)), false)).contains("PROCESSED");
        assertThat(rowStatus("billing_order", order)).isEqualTo("PARTIALLY_REFUNDED");

        // admin: the provider's health, a price checked against Stripe's
        mvc.perform(post("/admin/billing/provider/test").cookie(admin).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.test.apiVersion").value(StripeProvider.API_VERSION))
                .andExpect(jsonPath("$.test.mode").value("test")).andExpect(jsonPath("$.live.provider").value("FAKE"));
        mvc.perform(post("/admin/billing/prices/" + offer3Price + "/check").cookie(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.test.differences").isEmpty());
        mvc.perform(post("/admin/billing/prices/" + offer2Price + "/check").cookie(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.test.differences[0]").value(
                        org.hamcrest.Matchers.startsWith("amountTtcCents")));
    }

    @Test
    void aDisputeOrARefundOfASubscriptionsPaymentIsDoneNotFailed() throws Exception {
        // a subscription's invoice is paid by Stripe Billing: no order holds its payment
        String charge = """
                {"id":"dp_%s","payment_intent":"pi_sub_%s","amount":2280,"currency":"eur","status":"needs_response"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8), UUID.randomUUID().toString().substring(0, 8));
        assertThat(webhook("charge.dispute.created", charge, false)).startsWith("200").contains("IGNORED");
        assertThat(webhook("charge.refunded", charge.replace("\"status\":\"needs_response\"", "\"amount_refunded\":2280"),
                false)).startsWith("200").contains("IGNORED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_event WHERE status = 'FAILED' AND payload::text LIKE ?",
                Integer.class, "%pi_sub_%")).isZero();
    }

    @Test
    void aSepaOrderWaitsForTheAsyncConfirmation() throws Exception {
        Cookie c = customer(uniqueEmail());
        String order = JsonPath.read(mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + topUpPrice + "\"}")
                .cookie(c)).andReturn().getResponse().getContentAsString(), "$.orderId");
        String session = """
                {"mode":"payment","payment_status":"%s","payment_intent":"pi_sepa_%s","amount_total":6000,"currency":"eur",
                 "metadata":{"order_id":"%s"}}""";
        webhook("checkout.session.completed", session.formatted("unpaid", order.substring(0, 6), order), false);
        assertThat(rowStatus("billing_order", order)).isEqualTo("PENDING_PAYMENT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice WHERE order_id = ?::uuid", Integer.class, order)).isZero();
        webhook("checkout.session.async_payment_succeeded", session.formatted("paid", order.substring(0, 6), order), false);
        assertThat(rowStatus("billing_order", order)).isEqualTo("PAID");
    }

    @Test
    void aTrialWithTheCardAskedConvertsThenChangesLevel() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email);
        MvcResult r = mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + offer2Price + "\",\"trial\":true}")
                .cookie(c)).andExpect(status().isCreated()).andReturn();
        String row = JsonPath.read(r.getResponse().getContentAsString(), "$.subscriptionId");
        assertThat(last("/v1/checkout/sessions").get("body")).contains("mode=subscription", "line_items[0][price]=price_b2",
                "subscription_data[trial_period_days]=90", "payment_method_collection=always",
                "subscription_data[trial_settings][end_behavior][missing_payment_method]=cancel",
                "subscription_data[metadata][subscription_row]=" + row, "subscription_data[metadata][price_id]=" + offer2Price,
                "consent_collection[terms_of_service]=required");
        String sub = "sub_" + row.substring(0, 8);
        long now = Instant.now().getEpochSecond();
        assertThat(webhook("customer.subscription.created", """
                {"id":"%s","status":"trialing","trial_end":%d,"metadata":{"subscription_row":"%s","price_id":"%s"},
                 "items":{"data":[{"current_period_start":%d,"current_period_end":%d}]}}"""
                .formatted(sub, now + 90 * 86400, row, offer2Price, now, now + 90 * 86400), false)).contains("PROCESSED");
        assertThat(rowStatus("billing_subscription", row)).isEqualTo("TRIALING");
        assertThat(roles(email)).contains("CUSTOMER");

        // a cancellation asked in the customer portal, then withdrawn: recorded, confirmed by email (CGUV 6.1)
        String updated = """
                {"id":"%s","status":"trialing","cancel_at_period_end":%s,"metadata":{"subscription_row":"%s"},
                 "items":{"data":[]}}""";
        assertThat(webhook("customer.subscription.updated", updated.formatted(sub, true, row),
                "{\"cancel_at_period_end\":false}", false)).contains("PROCESSED");
        assertThat(jdbc.queryForObject("SELECT cancel_at_period_end FROM billing_subscription WHERE id = ?::uuid",
                Boolean.class, row)).isTrue();
        assertThat(webhook("customer.subscription.updated", updated.formatted(sub, false, row),
                "{\"cancel_at_period_end\":true}", false)).contains("PROCESSED");
        assertThat(jdbc.queryForObject("SELECT cancel_at_period_end FROM billing_subscription WHERE id = ?::uuid",
                Boolean.class, row)).isFalse();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM email_outbox WHERE template IN ('BILLING_SUBSCRIPTION_CANCEL_SCHEDULED',
                    'BILLING_SUBSCRIPTION_CANCEL_REVOKED') AND recipient = ?""", Integer.class, email)).isEqualTo(2);
        String invoice = """
                {"billing_reason":"%s","amount_paid":%d,"currency":"eur","hosted_invoice_url":"https://invoice.stripe.test/x",
                 "parent":{"subscription_details":{"subscription":"%s","metadata":{"subscription_row":"%s","price_id":"%s"}}},
                 "lines":{"data":[{"period":{"start":%d,"end":%d},"parent":{"subscription_item_details":{"proration":false}}}]}}""";
        assertThat(webhook("invoice.paid", invoice.formatted("subscription_create", 0, sub, row, offer2Price, now,
                now + 90 * 86400), false)).contains("IGNORED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice WHERE subscription_id = ?::uuid", Integer.class, row)).isZero();

        // the end of the trial: Stripe's first cycle invoice, paid
        long start = now + 90 * 86400;
        assertThat(webhook("invoice.paid", invoice.formatted("subscription_cycle", 2280, sub, row, offer2Price, start,
                start + 30 * 86400), false)).contains("PROCESSED");
        assertThat(rowStatus("billing_subscription", row)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT total_ttc_cents FROM invoice WHERE subscription_id = ?::uuid", Integer.class, row))
                .isEqualTo(2280);

        // upgrade: the item's price, the proration invoiced at once, our price in the metadata
        mvc.perform(postJson("/account/billing/subscriptions/" + row + "/change", "{\"priceId\":\"" + offer3Price + "\"}")
                .cookie(c)).andExpect(status().isOk()).andExpect(jsonPath("$.effective").value("NOW"));
        assertThat(last("/v1/subscriptions/" + sub).get("body")).contains("items[0][id]=si_1", "items[0][price]=price_b3",
                "proration_behavior=always_invoice", "metadata[price_id]=" + offer3Price);
        assertThat(roles(email)).doesNotContain("LLM_ROUTER"); // applied at Stripe's confirmation
        assertThat(webhook("invoice.paid", invoice.formatted("subscription_update", 3600, sub, row, offer3Price, start,
                start + 30 * 86400), false)).contains("PROCESSED");
        assertThat(roles(email)).contains("LLM_ROUTER");

        // downgrade at the period's end: a subscription schedule of two phases
        mvc.perform(postJson("/account/billing/subscriptions/" + row + "/change", "{\"priceId\":\"" + offer2Price + "\"}")
                .cookie(c)).andExpect(status().isOk()).andExpect(jsonPath("$.effective").value("PERIOD_END"));
        assertThat(last("/v1/subscription_schedules").get("body")).contains("from_subscription=" + sub);
        Map<String, String> phases = CALLS.stream().filter(x -> x.get("path").startsWith("/v1/subscription_schedules/sub_sched_"))
                .reduce((a, b) -> b).orElseThrow();
        assertThat(phases.get("body")).contains("phases[0][items][0][price]=price_old", "phases[1][items][0][price]=price_b2",
                "phases[1][metadata][price_id]=" + offer2Price, "end_behavior=release");

        // strong authentication: the hosted invoice's link by email; then the end
        webhook("invoice.payment_action_required", invoice.formatted("subscription_cycle", 0, sub, row, offer3Price, start,
                start + 30 * 86400), false);
        assertThat(jdbc.queryForObject("""
                SELECT params->>'link' FROM email_outbox WHERE recipient = ? AND template = 'BILLING_PAYMENT_ACTION_REQUIRED'""",
                String.class, email)).isEqualTo("https://invoice.stripe.test/x");
        mvc.perform(postJson("/account/billing/portal", "{}").cookie(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.startsWith("https://billing.stripe.test/")));
        webhook("customer.subscription.deleted", "{\"id\":\"" + sub + "\",\"metadata\":{}}", false);
        assertThat(rowStatus("billing_subscription", row)).isEqualTo("CANCELED");
        assertThat(roles(email)).doesNotContain("CUSTOMER");
    }
}
