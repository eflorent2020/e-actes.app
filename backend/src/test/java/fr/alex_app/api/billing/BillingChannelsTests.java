package fr.alex_app.api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.billing.payments.FakeProvider;
import fr.alex_app.api.billing.payments.Payments;
import jakarta.servlet.http.Cookie;

/**
 * Test and live side by side (MODOP-Stripe.md): the billing testers pay on the test channel, everyone else on the
 * live one; invoices, trials, customers and events stay apart; the catalogue follows on both channels; the test
 * data can be purged without touching live.
 */
class BillingChannelsTests extends IntegrationTest {

    @Autowired
    Payments channels;

    UUID offerPrice;
    UUID topUpPrice;
    String offerCode;

    @BeforeEach
    void catalogue() {
        if (jdbc.queryForObject("SELECT count(*) FROM billing_seller", Integer.class) == 0) {
            jdbc.update("""
                    INSERT INTO billing_seller (valid_from, legal_name, legal_form, address, siren, vat_number, vat_regime,
                        late_payment_terms, contact_email)
                    VALUES (now() - interval '1 day', 'alex-app SAS', 'SAS', '1 rue\n75001 Paris', '732829320',
                        'FR44732829320', 'STANDARD', 'Pénalités : 3 fois le taux légal ; 40 €.', 'f@alex-app.fr')""");
        }
        String family = "C" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        offerCode = "chan-" + UUID.randomUUID().toString().substring(0, 8);
        UUID offer = product(offerCode, "SUBSCRIPTION", family, "{CUSTOMER}");
        offerPrice = price(offer, 1900, "MONTH", 90);
        UUID topUp = product("chantop-" + UUID.randomUUID().toString().substring(0, 8), "ONE_OFF", "CHANTOP", "{FREEBIE}");
        topUpPrice = price(topUp, 5000, "NONE", 0);
    }

    private UUID product(String code, String kind, String family, String roles) {
        return jdbc.queryForObject("""
                INSERT INTO billing_product (code, display_name, kind, family, tier, fulfillments, grants_roles,
                    eligible_roles, purchasable, active)
                VALUES (?, ?, ?, ?, 1, '{ROLE}', ?::text[], '{USER}', true, true) RETURNING id""", UUID.class,
                code, "Offre " + code, kind, family, roles);
    }

    private UUID price(UUID product, int ht, String interval, int trialDays) {
        return jdbc.queryForObject("""
                INSERT INTO billing_price (product_id, amount_ht_cents, billing_interval, trial_days, active)
                VALUES (?, ?, ?, ?, true) RETURNING id""", UUID.class, product, ht, interval, trialDays);
    }

    private Cookie customer(String email, String siren, String... roles) throws Exception {
        Cookie c = registeredUser(email, roles);
        mvc.perform(put("/account/billing").cookie(c).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                {"company":"Cabinet Canal","address":{"line1":"2 rue du Palais","postalCode":"75004","city":"Paris"},"siren":"%s"}""".formatted(siren)))
                .andExpect(status().isOk());
        return c;
    }

    private MvcResult checkout(Cookie c, UUID price, boolean trial) throws Exception {
        return mvc.perform(postJson("/account/billing/checkout", """
                {"termsVersion":"2027-01-01","priceId":"%s","trial":%s}""".formatted(price, trial)).cookie(c)).andReturn();
    }

    private void pay(MvcResult r) throws Exception {
        String url = JsonPath.read(r.getResponse().getContentAsString(), "$.checkoutUrl");
        mvc.perform(post("/payments/fake/checkout/" + url.substring(url.lastIndexOf('/') + 1) + "/pay"))
                .andExpect(status().isOk());
    }

    private String one(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    @Test
    void aTesterPaysOnTheTestChannelWithItsOwnNumbering() throws Exception {
        String tester = uniqueEmail();
        String client = uniqueEmail();
        Cookie t = customer(tester, "552100554", "USER", "BILLING_TESTER");
        Cookie c = customer(client, "552100554");

        mvc.perform(get("/account/billing/status").cookie(t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentsOpen").value(true)).andExpect(jsonPath("$.testMode").value(true));
        mvc.perform(get("/account/billing/status").cookie(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.testMode").value(false));
        mvc.perform(get("/billing/status")).andExpect(jsonPath("$.testMode").value(false));

        MvcResult rt = checkout(t, topUpPrice, false);
        assertThat(rt.getResponse().getStatus()).isEqualTo(201);
        pay(rt);
        MvcResult rc = checkout(c, topUpPrice, false);
        pay(rc);

        String testOrder = JsonPath.read(rt.getResponse().getContentAsString(), "$.orderId");
        String liveOrder = JsonPath.read(rc.getResponse().getContentAsString(), "$.orderId");
        assertThat(one("SELECT provider FROM billing_order WHERE id = ?::uuid", testOrder)).isEqualTo("FAKE_TEST");
        assertThat(one("SELECT provider FROM billing_order WHERE id = ?::uuid", liveOrder)).isEqualTo("FAKE");
        assertThat(one("SELECT number FROM invoice WHERE order_id = ?::uuid", testOrder)).startsWith("TEST-F");
        assertThat(one("SELECT number FROM invoice WHERE order_id = ?::uuid", liveOrder)).matches("F\\d{4}-\\d{6}");
        // the test invoices are never in the legal numbering's check
        mvc.perform(get("/admin/billing/invoices/sequence-check").cookie(adminSession(uniqueEmail())))
                .andExpect(jsonPath("$[?(@.series == 'T')]").isEmpty());
        // the tester's emails say it is a test
        assertThat(one("""
                SELECT params->>'testMode' FROM email_outbox WHERE template = 'BILLING_ORDER_PAID'
                  AND user_id = (SELECT id FROM app_user WHERE email = ?)""", tester)).isEqualTo("1");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM email_outbox WHERE template = 'BILLING_ORDER_PAID' AND params->>'testMode' IS NOT NULL
                  AND user_id = (SELECT id FROM app_user WHERE email = ?)""", Integer.class, client)).isZero();
        // one customer per channel
        assertThat(one("SELECT provider FROM payment_customer WHERE user_id = (SELECT id FROM app_user WHERE email = ?)",
                tester)).isEqualTo("FAKE_TEST");
    }

    @Test
    void aTrialOnTheTestChannelDoesNotUseUpTheRealOne() throws Exception {
        String siren = "732829320";
        jdbc.update("DELETE FROM trial_usage WHERE siren = ?", siren);
        Cookie t = customer(uniqueEmail(), siren, "USER", "BILLING_TESTER");
        pay(checkout(t, offerPrice, true));
        Cookie c = customer(uniqueEmail(), siren);
        MvcResult live = checkout(c, offerPrice, true);
        assertThat(live.getResponse().getStatus()).as(live.getResponse().getContentAsString()).isEqualTo(201);
        Cookie t2 = customer(uniqueEmail(), siren, "USER", "BILLING_TESTER");
        assertThat(checkout(t2, offerPrice, true).getResponse().getContentAsString()).contains("TRIAL_ALREADY_USED");
    }

    @Test
    void theCatalogueFollowsOnBothChannels() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        mvc.perform(postJson("/admin/billing/catalog/reconcile", "{}").cookie(admin)).andExpect(status().isOk());
        assertThat(one("SELECT external_price_ref FROM billing_price WHERE id = ?", offerPrice)).startsWith("fprice_");
        assertThat(one("SELECT external_price_ref_test FROM billing_price WHERE id = ?", offerPrice))
                .startsWith("fprice_test_");
        mvc.perform(post("/admin/billing/prices/" + offerPrice + "/check").cookie(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.live.differences").isEmpty())
                .andExpect(jsonPath("$.test.differences").isEmpty());

        // a new price gets its provider prices on both channels as soon as it is added
        UUID product = jdbc.queryForObject("SELECT product_id FROM billing_price WHERE id = ?", UUID.class, offerPrice);
        mvc.perform(postJson("/admin/billing/products/" + product + "/prices",
                "{\"amountHtCents\":2900,\"billingInterval\":\"MONTH\",\"trialDays\":90}").cookie(admin))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM billing_price WHERE product_id = ? AND amount_ht_cents = 2900
                  AND external_price_ref IS NOT NULL AND external_price_ref_test IS NOT NULL""", Integer.class, product))
                .isEqualTo(1);
    }

    @Test
    void theTestDataArePurgedAndLiveIsNeverTouched() throws Exception {
        String tester = uniqueEmail();
        Cookie t = customer(tester, "552100554", "USER", "BILLING_TESTER");
        pay(checkout(t, offerPrice, false));
        assertThat(one("SELECT array_to_string(roles, ',') FROM app_user WHERE email = ?", tester)).contains("CUSTOMER");
        Cookie c = customer(uniqueEmail(), "552100554");
        MvcResult live = checkout(c, topUpPrice, false);
        pay(live);
        String liveOrder = JsonPath.read(live.getResponse().getContentAsString(), "$.orderId");
        String liveInvoice = one("SELECT number FROM invoice WHERE order_id = ?::uuid", liveOrder);

        mvc.perform(postJson("/admin/billing/test-data/purge", "{}").cookie(adminSession(uniqueEmail())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.subscriptionsEnded").value(
                        org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice WHERE NOT livemode", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice_sequence WHERE series IN ('TF', 'TAV')",
                Integer.class)).isZero();
        assertThat(one("SELECT array_to_string(roles, ',') FROM app_user WHERE email = ?", tester))
                .doesNotContain("CUSTOMER");
        assertThat(one("SELECT number FROM invoice WHERE order_id = ?::uuid", liveOrder)).isEqualTo(liveInvoice);
        // a live invoice is never deleted
        assertThatThrownBy(() -> jdbc.update("DELETE FROM invoice WHERE number = ?", liveInvoice))
                .hasMessageContaining("never deleted");
    }

    @Test
    void aClientMadeTesterKeepsManagingItsRealSubscription() throws Exception {
        String email = uniqueEmail();
        Cookie c = customer(email, "552100554");
        pay(checkout(c, offerPrice, false));
        jdbc.update("UPDATE app_user SET roles = array_append(roles, 'BILLING_TESTER') WHERE email = ?", email);
        mvc.perform(postJson("/account/billing/portal", "{}").cookie(c)).andExpect(status().isOk());
        // the portal of the live channel, where the subscription is: no customer created on the test one
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_customer WHERE provider = 'FAKE_TEST'"
                + " AND user_id = (SELECT id FROM app_user WHERE email = ?)", Integer.class, email)).isZero();
    }

    @Test
    void theSalesSwitchClosesTheLiveChannelToClientsOnly() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        Cookie client = customer(uniqueEmail(), "552100554");
        Cookie tester = customer(uniqueEmail(), "552100554", "USER", "BILLING_TESTER");
        try {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/admin/settings")
                    .cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"billing.payments.open\":0}")).andExpect(status().isOk());
            mvc.perform(get("/billing/status")).andExpect(jsonPath("$.paymentsOpen").value(false));
            mvc.perform(get("/account/billing/status").cookie(client)).andExpect(jsonPath("$.paymentsOpen").value(false));
            assertThat(checkout(client, topUpPrice, false).getResponse().getContentAsString())
                    .contains("BILLING_DISABLED");
            // the testers go on paying in test
            mvc.perform(get("/account/billing/status").cookie(tester)).andExpect(jsonPath("$.paymentsOpen").value(true));
            assertThat(checkout(tester, topUpPrice, false).getResponse().getStatus()).isEqualTo(201);
        } finally {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/admin/settings")
                    .cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"billing.payments.open\":1}")).andExpect(status().isOk());
        }
        mvc.perform(get("/billing/status")).andExpect(jsonPath("$.paymentsOpen").value(true));
    }

    @Test
    void anAdminMakesABillingTester() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String email = uniqueEmail();
        Cookie c = customer(email, "552100554");
        UUID id = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        mvc.perform(put("/admin/users/" + id + "/roles").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\",\"BILLING_TESTER\"]}"))
                .andExpect(status().isOk());
        mvc.perform(get("/account/billing/status").cookie(c)).andExpect(jsonPath("$.testMode").value(true));
        assertThat(channels.test()).get().isInstanceOf(FakeProvider.class);
    }
}
