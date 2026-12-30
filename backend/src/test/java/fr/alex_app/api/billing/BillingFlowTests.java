package fr.alex_app.api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.billing.fulfillment.Fulfillment;
import fr.alex_app.api.billing.payments.FakeProvider;
import fr.alex_app.api.billing.subscription.SubscriptionService;
import jakarta.servlet.http.Cookie;

/**
 * CONCEPTION-facturation.md §F18 with the FakeProvider, end to end: orders, subscriptions, trials, levels, the
 * recurring cases, refunds and disputes, invoices, account deletion, the backup kept 30 days.
 */
@Import(BillingFlowTests.Recording.class)
class BillingFlowTests extends IntegrationTest {

    /** A fulfillment that records what it is told, and fails on demand. */
    static class Recorder implements Fulfillment {
        final AtomicInteger paid = new AtomicInteger();
        final AtomicInteger refunded = new AtomicInteger();
        final List<String> disputes = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile boolean fail;

        @Override
        public String code() {
            return "TEST_RECORDER";
        }

        @Override
        public void onOrderPaid(Order order) {
            if (fail) {
                throw new IllegalStateException("recorder down");
            }
            paid.incrementAndGet();
        }

        @Override
        public void onOrderRefunded(Order order, int refundedCents, boolean forced) {
            refunded.addAndGet(refundedCents);
        }

        @Override
        public void onDispute(Order order, DisputeState state) {
            disputes.add(state.name());
        }
    }

    @TestConfiguration
    static class Recording {
        @Bean
        Recorder recorder() {
            return new Recorder();
        }
    }

    @Autowired
    Recorder recorder;

    @Autowired
    fr.alex_app.api.billing.payments.Payments channels;

    FakeProvider fake;

    @org.junit.jupiter.api.BeforeEach
    void liveFake() {
        fake = (FakeProvider) channels.live().orElseThrow();
    }

    @Autowired
    SubscriptionService subscriptions;

    UUID offer2;
    UUID offer2Price;
    UUID offer3;
    UUID offer3Price;
    UUID topUpPrice;

    @BeforeEach
    void catalogue() {
        recorder.fail = false;
        if (jdbc.queryForObject("SELECT count(*) FROM billing_seller", Integer.class) == 0) {
            jdbc.update("""
                    INSERT INTO billing_seller (valid_from, legal_name, legal_form, share_capital, address, siren, rcs,
                        vat_number, vat_regime, late_payment_terms, contact_email)
                    VALUES (now() - interval '1 day', 'alex-app SAS', 'SAS', '1 000 €', '1 rue du Test\n75001 Paris',
                        '732829320', 'RCS Paris 732 829 320', 'FR44732829320', 'STANDARD',
                        'Pénalités de retard : 3 fois le taux d''intérêt légal ; indemnité forfaitaire de 40 €.',
                        'facturation@alex-app.fr')""");
        }
        String family = "F" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        offer2 = product("byok", "SUBSCRIPTION", family, 1, "{ROLE,BACKUP_QUOTA}", "{CUSTOMER}",
                "{\"backup_quota_bytes\": 10000000000}");
        offer2Price = price(offer2, 1900, "MONTH", 90);
        offer3 = product("ia", "SUBSCRIPTION", family, 2, "{ROLE,BACKUP_QUOTA,LLM_ALLOWANCE}", "{CUSTOMER,LLM_ROUTER}",
                "{\"backup_quota_bytes\": 10000000000, \"llm_plan\": \"offert\"}");
        offer3Price = price(offer3, 4900, "MONTH", 90);
        UUID topUp = product("recharge", "ONE_OFF", "TOPUP", 1, "{TEST_RECORDER}", "{}", "{}");
        topUpPrice = price(topUp, 5000, "NONE", 0);
    }

    private UUID product(String prefix, String kind, String family, int tier, String fulfillments, String roles,
            String config) {
        return jdbc.queryForObject("""
                INSERT INTO billing_product (code, display_name, kind, family, tier, fulfillments, grants_roles, config,
                    eligible_roles, purchasable, active)
                VALUES (?, ?, ?, ?, ?, ?::text[], ?::text[], ?::jsonb, '{USER}', true, true) RETURNING id""", UUID.class,
                prefix + "-" + UUID.randomUUID().toString().substring(0, 8), "Offre " + prefix, kind, family, tier,
                fulfillments, roles, config);
    }

    private UUID price(UUID product, int ht, String interval, int trialDays) {
        return jdbc.queryForObject("""
                INSERT INTO billing_price (product_id, amount_ht_cents, billing_interval, trial_days, active)
                VALUES (?, ?, ?, ?, true) RETURNING id""", UUID.class, product, ht, interval, trialDays);
    }

    /** A valid SIREN (Luhn), different each time. */
    private static String siren() {
        int[] d = new int[9];
        for (int i = 0; i < 8; i++) {
            d[i] = ThreadLocalRandom.current().nextInt(10);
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

    private Cookie customer(String email, String siren) throws Exception {
        Cookie c = registeredUser(email);
        mvc.perform(put("/account/billing").cookie(c).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                {"company":"Cabinet Test","address":{"line1":"2 rue du Palais","postalCode":"75004","city":"Paris"},"siren":"%s"}""".formatted(siren)))
                .andExpect(status().isOk());
        return c;
    }

    private UUID id(String email) {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
    }

    private String roles(String email) {
        return jdbc.queryForObject("SELECT array_to_string(roles, ',') FROM app_user WHERE email = ?", String.class, email);
    }

    private MvcResult checkout(Cookie c, UUID price, boolean trial) throws Exception {
        return mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + price + "\",\"trial\":" + trial + "}")
                .cookie(c)).andReturn();
    }

    private static String json(MvcResult r, String path) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), path);
    }

    private static String checkoutId(MvcResult r) throws Exception {
        String url = json(r, "$.checkoutUrl");
        return url.substring(url.lastIndexOf('/') + 1);
    }

    private void fakeAction(String path) throws Exception {
        mvc.perform(post("/payments/fake/" + path)).andExpect(status().isOk());
    }

    private String orderStatus(String orderId) {
        return jdbc.queryForObject("SELECT status FROM billing_order WHERE id = ?::uuid", String.class, orderId);
    }

    private int invoices(String email, String kind) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM invoice WHERE user_id = (SELECT id FROM app_user WHERE email = ?) AND kind = ?""",
                Integer.class, email, kind);
    }

    private String externalSub(String subscriptionId) {
        return jdbc.queryForObject("SELECT external_id FROM billing_subscription WHERE id = ?::uuid", String.class,
                subscriptionId);
    }

    private String subStatus(String subscriptionId) {
        return jdbc.queryForObject("SELECT status FROM billing_subscription WHERE id = ?::uuid", String.class,
                subscriptionId);
    }

    private int templateCount(String template) {
        return jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE template = ?", Integer.class, template);
    }

    /** A subscription paid now (no trial), returns its id. */
    private String subscribe(Cookie c, UUID price) throws Exception {
        MvcResult r = checkout(c, price, false);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        fakeAction("checkout/" + checkoutId(r) + "/pay");
        return json(r, "$.subscriptionId");
    }

    // ------------------------------------------------------------------ orders

    @Test
    void anOrderGoesFromCheckoutToInvoiceOnlyThroughTheSignedEvent() throws Exception {
        String email = uniqueEmail();
        Cookie bare = registeredUser(email);
        mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + topUpPrice + "\"}").cookie(bare))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILLING_PROFILE_REQUIRED"));
        mvc.perform(put("/account/billing").cookie(bare).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                {"company":"Cabinet Test","address":{"line1":"2 rue du Palais","postalCode":"75004","city":"Paris"},"siren":"%s"}""".formatted(siren())))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_sync_queue WHERE user_id = ?", Integer.class,
                id(email))).isEqualTo(1);

        // the general terms: accepted, in the version in force
        mvc.perform(postJson("/account/billing/checkout", "{\"priceId\":\"" + topUpPrice + "\"}").cookie(bare))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("TERMS_NOT_ACCEPTED"));
        mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2020-01-01\",\"priceId\":\""
                + topUpPrice + "\"}").cookie(bare)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("TERMS_OUTDATED"));

        MvcResult r = checkout(bare, topUpPrice, false);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String order = json(r, "$.orderId");
        assertThat(orderStatus(order)).isEqualTo("PENDING_PAYMENT");
        assertThat(jdbc.queryForObject("SELECT buyer_snapshot->>'termsVersion' FROM billing_order WHERE id = ?::uuid",
                String.class, order)).isEqualTo("2027-01-01");

        // the browser comes back without any event: nothing
        mvc.perform(get("/account/billing/orders/" + order).cookie(bare)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_PAYMENT")).andExpect(jsonPath("$.invoiceId").doesNotExist());
        int before = recorder.paid.get();

        fakeAction("checkout/" + checkoutId(r) + "/pay");
        MvcResult paid = mvc.perform(get("/account/billing/orders/" + order).cookie(bare)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.totalCents").value(6000)).andReturn();
        assertThat(recorder.paid.get()).isEqualTo(before + 1);
        assertThat(invoices(email, "INVOICE")).isEqualTo(1);
        assertThat(emails(email, "BILLING_ORDER_PAID")).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT params->>'termsUrl' FROM email_outbox WHERE template = 'BILLING_ORDER_PAID'
                    AND user_id = (SELECT id FROM app_user WHERE email = ?)""", String.class, email))
                .endsWith("/conditions-generales");
        String invoice = json(paid, "$.invoiceId");

        // the PDF to its holder only, a Factur-X with its XML
        byte[] pdf = mvc.perform(get("/account/billing/invoices/" + invoice + ".pdf").cookie(bare))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDDocumentNameDictionary names = doc.getDocumentCatalog().getNames();
            assertThat(names.getEmbeddedFiles().getNames()).containsKey("factur-x.xml");
            byte[] xml = names.getEmbeddedFiles().getNames().get("factur-x.xml").getEmbeddedFile().toByteArray();
            String text = new String(xml, java.nio.charset.StandardCharsets.UTF_8);
            assertThat(text).contains("<ram:GrandTotalAmount>60.00</ram:GrandTotalAmount>")
                    .contains("<ram:TaxTotalAmount currencyID=\"EUR\">10.00</ram:TaxTotalAmount>");
            javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
            assertThat(doc.getDocumentCatalog().getMetadata().exportXMPMetadata().readAllBytes()).isNotEmpty();
        }
        Cookie other = registeredUser(uniqueEmail());
        mvc.perform(get("/account/billing/invoices/" + invoice + ".pdf").cookie(other)).andExpect(status().isNotFound());
        mvc.perform(get("/account/billing/orders/" + order).cookie(other)).andExpect(status().isNotFound());

        // a late expiry is a step back: ignored, still paid
        String expired = jdbc.queryForObject("""
                SELECT count(*) FROM payment_event WHERE status = 'IGNORED'""", Integer.class).toString();
        fake.checkoutAction(checkoutId(r), "abandon");
        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_event WHERE status = 'IGNORED'", Integer.class))
                .isEqualTo(Integer.parseInt(expired) + 1);
    }

    @Test
    void aBadSignatureWritesNothingAndAReplayDoesNothingTwice() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        MvcResult r = checkout(c, topUpPrice, false);
        String order = json(r, "$.orderId");
        String body = """
                {"id":"fevt_forged_%s","type":"payment.succeeded","livemode":true,"data":{"order":"%s","payment":"fpay_x","amount":6000,"currency":"EUR"}}"""
                .formatted(UUID.randomUUID(), order);
        mvc.perform(post("/payments/webhook/fake").contentType(MediaType.APPLICATION_JSON).content(body)
                .header(FakeProvider.SIGNATURE, "00")).andExpect(status().isBadRequest());
        mvc.perform(post("/payments/webhook/fake").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_event WHERE payload->'data'->>'order' = ?",
                Integer.class, order)).isZero();
        assertThat(orderStatus(order)).isEqualTo("PENDING_PAYMENT");

        // signed: processed once, the same event again changes nothing
        mvc.perform(post("/payments/webhook/fake").contentType(MediaType.APPLICATION_JSON).content(body)
                .header(FakeProvider.SIGNATURE, fake.sign(body))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));
        mvc.perform(post("/payments/webhook/fake").contentType(MediaType.APPLICATION_JSON).content(body)
                .header(FakeProvider.SIGNATURE, fake.sign(body))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));
        assertThat(invoices(email, "INVOICE")).isEqualTo(1);

        // an event of the other channel's mode is ignored
        String test = body.replace("\"livemode\":true", "\"livemode\":false").replace("fevt_forged_", "fevt_test_");
        mvc.perform(post("/payments/webhook/fake").contentType(MediaType.APPLICATION_JSON).content(test)
                .header(FakeProvider.SIGNATURE, fake.sign(test))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IGNORED"));
    }

    @Test
    void aDifferentAmountLeavesTheOrderWaitingAndTellsTheAdmins() throws Exception {
        adminSession(uniqueEmail());
        Cookie c = customer(uniqueEmail(), siren());
        String order = json(checkout(c, topUpPrice, false), "$.orderId");
        int anomalies = templateCount("BILLING_ADMIN_PAYMENT_ANOMALY");
        String body = """
                {"id":"fevt_amount_%s","type":"payment.succeeded","livemode":true,"data":{"order":"%s","payment":"fpay_y","amount":100,"currency":"EUR"}}"""
                .formatted(UUID.randomUUID(), order);
        mvc.perform(post("/payments/webhook/fake").contentType(MediaType.APPLICATION_JSON).content(body)
                .header(FakeProvider.SIGNATURE, fake.sign(body))).andExpect(jsonPath("$.status").value("IGNORED"));
        assertThat(orderStatus(order)).isEqualTo("PENDING_PAYMENT");
        assertThat(templateCount("BILLING_ADMIN_PAYMENT_ANOMALY")).isGreaterThan(anomalies);
    }

    @Test
    void aFailingFulfillmentRollsEverythingBackAndTheEventCanBeReplayed() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        MvcResult r = checkout(c, topUpPrice, false);
        String order = json(r, "$.orderId");
        recorder.fail = true;
        int failures = templateCount("BILLING_ADMIN_FULFILLMENT_FAILED");
        mvc.perform(post("/payments/fake/checkout/" + checkoutId(r) + "/pay")).andExpect(status().isInternalServerError());
        assertThat(orderStatus(order)).isEqualTo("PENDING_PAYMENT");
        assertThat(invoices(email, "INVOICE")).isZero();
        assertThat(templateCount("BILLING_ADMIN_FULFILLMENT_FAILED")).isGreaterThan(failures);
        String event = jdbc.queryForObject("""
                SELECT event_id FROM payment_event WHERE payload->'data'->>'order' = ? AND status = 'FAILED'""",
                String.class, order);
        // the provider retries a failed event for days: the admins are alerted once, not at every attempt
        int alerted = templateCount("BILLING_ADMIN_FULFILLMENT_FAILED");
        mvc.perform(post("/admin/billing/events/FAKE/" + event + "/replay").cookie(admin).with(csrf()));
        assertThat(templateCount("BILLING_ADMIN_FULFILLMENT_FAILED")).isEqualTo(alerted);

        recorder.fail = false;
        mvc.perform(post("/admin/billing/events/FAKE/" + event + "/replay").cookie(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PROCESSED"));
        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(invoices(email, "INVOICE")).isEqualTo(1);
        // the rolled-back attempt took no number: no gap
        mvc.perform(get("/admin/billing/invoices/sequence-check").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.gaps > 0)]").isEmpty());
    }

    @Test
    void anExpiredCheckoutOfADeletedOrderIsIgnoredWithoutAlert() throws Exception {
        // the acceptance cleanup deletes its orders; their open payment pages expired 24 h later and every provider
        // retry alerted the admins (« unknown target: order … »)
        Cookie c = customer(uniqueEmail(), siren());
        MvcResult r = checkout(c, topUpPrice, false);
        String order = json(r, "$.orderId");
        jdbc.update("DELETE FROM billing_order WHERE id = ?::uuid", order);
        int failures = templateCount("BILLING_ADMIN_FULFILLMENT_FAILED");
        fakeAction("checkout/" + checkoutId(r) + "/abandon");
        assertThat(templateCount("BILLING_ADMIN_FULFILLMENT_FAILED")).isEqualTo(failures);
        assertThat(jdbc.queryForObject("""
                SELECT status FROM payment_event WHERE payload->'data'->>'order' = ? ORDER BY received_at DESC LIMIT 1""",
                String.class, order)).isEqualTo("IGNORED");
    }

    @Test
    void refundsAndDisputesGiveCreditNotesAtTheProvidersConfirmation() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        MvcResult r = checkout(c, topUpPrice, false);
        String order = json(r, "$.orderId");
        fakeAction("checkout/" + checkoutId(r) + "/pay");

        int refunded = recorder.refunded.get();
        mvc.perform(postJson("/admin/billing/orders/" + order + "/refund", "{\"amountCents\":1000}").cookie(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(postJson("/admin/billing/orders/" + order + "/refund",
                "{\"amountCents\":1000,\"reason\":\"geste\"}").cookie(admin)).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PARTIALLY_REFUNDED");
        assertThat(recorder.refunded.get()).isEqualTo(refunded + 1000);
        assertThat(invoices(email, "CREDIT_NOTE")).isEqualTo(1);
        assertThat(emails(email, "BILLING_REFUND_ISSUED")).isEqualTo(1);
        // the sales page knows payments are open (the fake provider here), without a session
        mvc.perform(get("/billing/status")).andExpect(status().isOk()).andExpect(jsonPath("$.paymentsOpen").value(true));
        // the account's list: the credit note names the invoice it corrects, every document has its subject
        String corrected = jdbc.queryForObject("SELECT number FROM invoice WHERE order_id = ?::uuid AND kind = 'INVOICE'",
                String.class, order);
        mvc.perform(get("/account/billing/invoices").cookie(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.kind == 'CREDIT_NOTE')].correctsNumber").value(corrected))
                .andExpect(jsonPath("$[?(@.kind == 'INVOICE')].correctsNumber").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$[0].subject").isNotEmpty());
        mvc.perform(postJson("/admin/billing/orders/" + order + "/refund",
                "{\"amountCents\":6000,\"reason\":\"trop\"}").cookie(admin)).andExpect(status().isBadRequest());
        mvc.perform(postJson("/admin/billing/orders/" + order + "/refund", "{\"reason\":\"le reste\"}").cookie(admin))
                .andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("""
                SELECT sum(total_ttc_cents) FROM invoice WHERE order_id = ?::uuid AND kind = 'CREDIT_NOTE'""",
                Integer.class, order)).isEqualTo(6000);

        // a dispute on another order: frozen, then lost (credit note of what remains)
        MvcResult r2 = checkout(c, topUpPrice, false);
        String order2 = json(r2, "$.orderId");
        fakeAction("checkout/" + checkoutId(r2) + "/pay");
        String payment = jdbc.queryForObject("SELECT external_payment_id FROM billing_order WHERE id = ?::uuid",
                String.class, order2);
        fakeAction("payments/" + payment + "/dispute-open");
        assertThat(orderStatus(order2)).isEqualTo("DISPUTED");
        fakeAction("payments/" + payment + "/dispute-lost");
        assertThat(orderStatus(order2)).isEqualTo("REFUNDED");
        assertThat(recorder.disputes).contains("OPENED", "LOST");
        assertThat(invoices(email, "CREDIT_NOTE")).isEqualTo(3);
        mvc.perform(get("/admin/billing/orders/" + order2).cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(3));
    }

    @Test
    void aSepaDebitWaitsWithoutInvoiceAndAnInvoiceNeverChanges() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        MvcResult r = checkout(c, topUpPrice, false);
        String order = json(r, "$.orderId");
        fakeAction("checkout/" + checkoutId(r) + "/sepa");
        assertThat(orderStatus(order)).isEqualTo("PENDING_PAYMENT");
        assertThat(invoices(email, "INVOICE")).isZero();
        fakeAction("checkout/" + checkoutId(r) + "/pay");
        assertThat(orderStatus(order)).isEqualTo("PAID");

        UUID invoice = jdbc.queryForObject("SELECT id FROM invoice WHERE order_id = ?::uuid", UUID.class, order);
        assertThatThrownBy(() -> jdbc.update("UPDATE invoice SET total_ht_cents = 1 WHERE id = ?", invoice))
                .hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM invoice WHERE id = ?", invoice))
                .hasMessageContaining("never deleted");
        jdbc.update("UPDATE invoice SET einvoice_status = 'NOT_REQUIRED' WHERE id = ?", invoice);

        // an abandoned page expires
        MvcResult r2 = checkout(c, topUpPrice, false);
        fakeAction("checkout/" + checkoutId(r2) + "/abandon");
        assertThat(orderStatus(json(r2, "$.orderId"))).isEqualTo("EXPIRED");
        MvcResult r3 = checkout(c, topUpPrice, false);
        fakeAction("checkout/" + checkoutId(r3) + "/refuse");
        assertThat(orderStatus(json(r3, "$.orderId"))).isEqualTo("FAILED");
        assertThat(emails(email, "BILLING_PAYMENT_FAILED")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ subscriptions

    @Test
    void aSubscriptionGivesRightsAndInvoicesEachPeriodThenGraceThenEnd() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        String sub = subscribe(c, offer2Price);
        assertThat(subStatus(sub)).isEqualTo("ACTIVE");
        assertThat(roles(email)).contains("CUSTOMER").doesNotContain("LLM_ROUTER");
        assertThat(jdbc.queryForObject("SELECT backup_quota_bytes FROM app_user WHERE email = ?", Long.class, email))
                .isEqualTo(10_000_000_000L);
        assertThat(invoices(email, "INVOICE")).isEqualTo(1);
        assertThat(emails(email, "BILLING_SUBSCRIPTION_STARTED")).isEqualTo(1);

        // one per family
        mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + offer3Price + "\"}").cookie(c))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBSCRIBED"));

        String ext = externalSub(sub);
        fakeAction("subscriptions/" + ext + "/renew");
        assertThat(invoices(email, "INVOICE")).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM invoice WHERE subscription_id = ?::uuid AND period_start IS NOT NULL""",
                Integer.class, sub)).isEqualTo(2);

        fakeAction("subscriptions/" + ext + "/past-due");
        assertThat(subStatus(sub)).isEqualTo("PAST_DUE");
        assertThat(roles(email)).contains("CUSTOMER");
        assertThat(emails(email, "BILLING_SUBSCRIPTION_PAST_DUE")).isEqualTo(1);
        jdbc.update("UPDATE billing_subscription SET grace_until = now() - interval '1 minute' WHERE id = ?::uuid", sub);
        subscriptions.endGraceOver();
        assertThat(subStatus(sub)).isEqualTo("CANCELED");
        assertThat(roles(email)).doesNotContain("CUSTOMER");
        assertThat(jdbc.queryForObject("SELECT backup_quota_bytes FROM app_user WHERE email = ?", Long.class, email)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM backup_retention WHERE user_id = ?", Integer.class, id(email)))
                .isEqualTo(1);
        assertThat(emails(email, "BACKUP_RETENTION_STARTED")).isEqualTo(1);
        // the account page says when the backups will be erased
        mvc.perform(get("/account/backup").cookie(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.purgeAfter").isNotEmpty());

        // subscribing again within the 30 days cancels the erasure
        subscribe(c, offer2Price);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM backup_retention WHERE user_id = ?", Integer.class, id(email)))
                .isZero();
        assertThat(roles(email)).contains("CUSTOMER");
    }

    @Test
    void aTrialOnOffer3GivesTheRightsWithoutInvoiceOncePerSirenThenConverts() throws Exception {
        String siren = siren();
        String email = uniqueEmail();
        Cookie c = customer(email, siren);
        MvcResult r = checkout(c, offer3Price, true);
        fakeAction("checkout/" + checkoutId(r) + "/pay");
        String sub = json(r, "$.subscriptionId");
        assertThat(subStatus(sub)).isEqualTo("TRIALING");
        assertThat(roles(email)).contains("CUSTOMER", "LLM_ROUTER");
        assertThat(invoices(email, "INVOICE")).isZero();
        assertThat(emails(email, "BILLING_TRIAL_STARTED")).isEqualTo(1);

        // the same firm with another account: no second trial, a subscription is still possible
        Cookie other = customer(uniqueEmail(), siren);
        mvc.perform(postJson("/account/billing/checkout", "{\"termsVersion\":\"2027-01-01\",\"priceId\":\"" + offer2Price + "\",\"trial\":true}")
                .cookie(other)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRIAL_ALREADY_USED"));
        assertThat(checkout(other, offer2Price, false).getResponse().getStatus()).isEqualTo(201);

        // the reminder at D − 7
        jdbc.update("UPDATE billing_subscription SET trial_end = now() + interval '6 days' WHERE id = ?::uuid", sub);
        subscriptions.remindTrials();
        subscriptions.remindTrials();
        assertThat(emails(email, "BILLING_TRIAL_ENDING")).isEqualTo(1);

        // 3 → 2 during the trial: now, no proration, no invoice
        mvc.perform(postJson("/account/billing/subscriptions/" + sub + "/change", "{\"priceId\":\"" + offer2Price + "\"}")
                .cookie(c)).andExpect(status().isOk()).andExpect(jsonPath("$.effective").value("NOW"));
        assertThat(roles(email)).contains("CUSTOMER").doesNotContain("LLM_ROUTER");
        assertThat(subStatus(sub)).isEqualTo("TRIALING");
        assertThat(invoices(email, "INVOICE")).isZero();

        // the end of the trial: the first payment, the first invoice
        fakeAction("subscriptions/" + externalSub(sub) + "/convert");
        assertThat(subStatus(sub)).isEqualTo("ACTIVE");
        assertThat(invoices(email, "INVOICE")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT total_ttc_cents FROM invoice WHERE subscription_id = ?::uuid",
                Integer.class, sub)).isEqualTo(2280);
        assertThat(emails(email, "BILLING_TRIAL_CONVERTED")).isEqualTo(1);
    }

    @Test
    void aTrialCanceledEndsAtItsDateWithoutPayment() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        MvcResult r = checkout(c, offer2Price, true);
        fakeAction("checkout/" + checkoutId(r) + "/pay");
        String sub = json(r, "$.subscriptionId");
        mvc.perform(postJson("/admin/billing/subscriptions/" + sub + "/extend-trial", "{\"days\":10}").cookie(admin))
                .andExpect(status().isOk());
        mvc.perform(postJson("/admin/billing/subscriptions/" + sub + "/cancel", "{\"atPeriodEnd\":true}").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cancelAtPeriodEnd").value(true));
        assertThat(roles(email)).contains("CUSTOMER");
        fakeAction("subscriptions/" + externalSub(sub) + "/convert");
        assertThat(subStatus(sub)).isEqualTo("CANCELED");
        assertThat(roles(email)).doesNotContain("CUSTOMER");
        assertThat(invoices(email, "INVOICE")).isZero();
    }

    @Test
    void anUpgradeIsImmediateWithAProratedInvoiceADowngradeWaitsForThePeriodEnd() throws Exception {
        adminSession(uniqueEmail());
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        String sub = subscribe(c, offer2Price);
        UUID grant = jdbc.queryForObject("""
                INSERT INTO oauth_grant (user_id, client_id, device_name, dpop_jkt, resources, scopes, expires_at)
                VALUES (?, 'alex-desktop', 'Poste', 'BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB',
                        '{https://ocr.alex-app.fr}', '{ocr:convert}', now() + interval '30 days') RETURNING id""",
                UUID.class, id(email));

        mvc.perform(postJson("/account/billing/subscriptions/" + sub + "/change", "{\"priceId\":\"" + offer3Price + "\"}")
                .cookie(c)).andExpect(status().isOk()).andExpect(jsonPath("$.effective").value("NOW"));
        assertThat(roles(email)).contains("CUSTOMER", "LLM_ROUTER");
        assertThat(jdbc.queryForObject("""
                SELECT total_ttc_cents FROM invoice WHERE subscription_id = ?::uuid ORDER BY issued_at DESC LIMIT 1""",
                Integer.class, sub)).isEqualTo(5880 - 2280);

        // 3 → 2: at the period's end; the AI is kept until then
        mvc.perform(postJson("/account/billing/subscriptions/" + sub + "/change", "{\"priceId\":\"" + offer2Price + "\"}")
                .cookie(c)).andExpect(status().isOk()).andExpect(jsonPath("$.effective").value("PERIOD_END"));
        assertThat(roles(email)).contains("LLM_ROUTER");
        mvc.perform(delete("/account/billing/subscriptions/" + sub + "/pending-change").cookie(c).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pendingPriceId").doesNotExist());
        mvc.perform(postJson("/account/billing/subscriptions/" + sub + "/change", "{\"priceId\":\"" + offer2Price + "\"}")
                .cookie(c)).andExpect(status().isOk());
        assertThat(emails(email, "BILLING_PLAN_CHANGE_SCHEDULED")).isEqualTo(2);
        int before = invoices(email, "INVOICE");
        fakeAction("subscriptions/" + externalSub(sub) + "/renew");
        assertThat(roles(email)).contains("CUSTOMER").doesNotContain("LLM_ROUTER");
        assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM oauth_grant WHERE id = ?", Boolean.class, grant))
                .isTrue();
        assertThat(invoices(email, "INVOICE")).isEqualTo(before + 1);
        assertThat(jdbc.queryForObject("""
                SELECT total_ttc_cents FROM invoice WHERE subscription_id = ?::uuid ORDER BY issued_at DESC LIMIT 1""",
                Integer.class, sub)).isEqualTo(2280);

        // an upgrade charged more than the difference: applied (it was collected), the admins told
        int anomalies = templateCount("BILLING_ADMIN_PAYMENT_ANOMALY");
        fake.nextProration(9999);
        mvc.perform(postJson("/account/billing/subscriptions/" + sub + "/change", "{\"priceId\":\"" + offer3Price + "\"}")
                .cookie(c)).andExpect(status().isOk());
        assertThat(templateCount("BILLING_ADMIN_PAYMENT_ANOMALY")).isGreaterThan(anomalies);
    }

    @Test
    void recurringCasesStrongAuthenticationAndSepa() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        String sub = subscribe(c, offer2Price);
        String ext = externalSub(sub);
        fakeAction("subscriptions/" + ext + "/action-required");
        assertThat(jdbc.queryForObject("""
                SELECT params->>'link' FROM email_outbox WHERE recipient = ? AND template = 'BILLING_PAYMENT_ACTION_REQUIRED'""",
                String.class, email)).contains("/payments/fake/pay/");
        fakeAction("subscriptions/" + ext + "/processing");
        assertThat(jdbc.queryForObject("SELECT payment_processing FROM billing_subscription WHERE id = ?::uuid",
                Boolean.class, sub)).isTrue();
        assertThat(invoices(email, "INVOICE")).isEqualTo(1);
        fakeAction("subscriptions/" + ext + "/renew");
        assertThat(jdbc.queryForObject("SELECT payment_processing FROM billing_subscription WHERE id = ?::uuid",
                Boolean.class, sub)).isFalse();
        assertThat(invoices(email, "INVOICE")).isEqualTo(2);
        fakeAction("subscriptions/" + ext + "/past-due");
        assertThat(subStatus(sub)).isEqualTo("PAST_DUE");

        mvc.perform(postJson("/account/billing/portal", "{}").cookie(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.containsString("/payments/fake/portal/")));
        mvc.perform(get("/account/billing/subscriptions").cookie(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("PAST_DUE")).andExpect(jsonPath("$[0].externalId").doesNotExist());
    }

    @Test
    void deletingTheAccountEndsSubscriptionsAndKeepsTheInvoices() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        String sub = subscribe(c, offer2Price);
        UUID user = id(email);
        UUID invoice = jdbc.queryForObject("SELECT id FROM invoice WHERE user_id = ?", UUID.class, user);
        mvc.perform(postJson("/account/deletion", "{\"password\":\"" + PASSWORD + "\"}").cookie(c))
                .andExpect(status().is2xxSuccessful());
        mvc.perform(postJson("/account/deletion/confirm",
                "{\"token\":\"" + emailedToken(email, "CONFIRM_DELETION") + "\"}")).andExpect(status().is2xxSuccessful());
        assertThat(subStatus(sub)).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("SELECT user_id FROM billing_subscription WHERE id = ?::uuid", UUID.class, sub))
                .isNull();
        Map<String, Object> kept = jdbc.queryForMap("SELECT user_id, buyer_snapshot->>'company' AS company FROM invoice WHERE id = ?",
                invoice);
        assertThat(kept.get("user_id")).isNull();
        assertThat(kept.get("company")).isEqualTo("Cabinet Test");
    }

    @Test
    void backupsAreErasedAfterTheRetentionButTheAccountStays() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email, siren());
        String sub = subscribe(c, offer2Price);
        fakeAction("subscriptions/" + externalSub(sub) + "/cancel");
        assertThat(subStatus(sub)).isEqualTo("CANCELED");
        assertThat(emails(email, "BILLING_SUBSCRIPTION_ENDED")).isEqualTo(1);
        jdbc.update("UPDATE backup_retention SET purge_after = now() + interval '3 days' WHERE user_id = ?", id(email));
        retention.run();
        assertThat(emails(email, "BACKUP_RETENTION_ENDING")).isEqualTo(1);
        jdbc.update("UPDATE backup_retention SET ended_at = now() - interval '31 days', purge_after = now() - interval '1 minute' WHERE user_id = ?",
                id(email));
        retention.run();
        assertThat(emails(email, "BACKUP_ERASED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email = ?", Integer.class, email)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM backup_retention WHERE user_id = ?", Integer.class, id(email)))
                .isZero();
    }

    @Autowired
    fr.alex_app.api.backup.BackupQuotaFulfillment retention;

    // ------------------------------------------------------------------ admin

    @Test
    void theAdminRoutesAreGuardedAndTheSellerHasASpecimen() throws Exception {
        Cookie user = registeredUser(uniqueEmail());
        mvc.perform(get("/admin/billing/orders").cookie(user)).andExpect(status().isForbidden());
        mvc.perform(get("/admin/billing/orders")).andExpect(status().isUnauthorized());
        Cookie admin = adminSession(uniqueEmail());
        mvc.perform(post("/admin/billing/seller/preview").cookie(admin)).andExpect(status().isForbidden());
        byte[] specimen = mvc.perform(post("/admin/billing/seller/preview").cookie(admin).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        int numbers = jdbc.queryForObject("SELECT COALESCE(sum(last_number), 0) FROM invoice_sequence", Integer.class);
        assertThat(specimen).isNotEmpty();
        assertThat(jdbc.queryForObject("SELECT COALESCE(sum(last_number), 0) FROM invoice_sequence", Integer.class))
                .isEqualTo(numbers);
        mvc.perform(postJson("/admin/billing/seller", "{\"legalName\":\"x\"}").cookie(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/admin/billing/dashboard").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.deferredRevenueHtCents.subscriptions").exists());
        mvc.perform(post("/admin/billing/provider/test").cookie(admin).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.live.provider").value("FAKE"))
                .andExpect(jsonPath("$.test.provider").value("FAKE_TEST"));
        mvc.perform(get("/admin/billing/invoices/export?from=2020-01-01T00:00:00Z&to=2100-01-01T00:00:00Z").cookie(admin))
                .andExpect(status().isOk());

        // the e-invoicing platform: credentials written, never read back
        MvcResult p = mvc.perform(postJson("/admin/billing/einvoicing",
                "{\"code\":\"pa-" + UUID.randomUUID().toString().substring(0, 6)
                        + "\",\"displayName\":\"PA\",\"apiBaseUrl\":\"https://pa.example\",\"mode\":\"TEST\"}").cookie(admin))
                .andExpect(status().isCreated()).andReturn();
        String platform = json(p, "$.id");
        mvc.perform(post("/admin/billing/einvoicing/" + platform + "/activate").cookie(admin).with(csrf()))
                .andExpect(status().isConflict());
        mvc.perform(put("/admin/billing/einvoicing/" + platform + "/credentials").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"credentials\":\"s3cr3t-value\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.credentialsSet").value(true));
        String all = mvc.perform(post("/admin/billing/einvoicing/" + platform + "/test").cookie(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lastTestResult").value(
                        org.hamcrest.Matchers.startsWith("CONFIGURED"))).andReturn().getResponse().getContentAsString();
        assertThat(all).doesNotContain("s3cr3t-value");
        mvc.perform(post("/admin/billing/einvoicing/" + platform + "/activate").cookie(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
    }
}
