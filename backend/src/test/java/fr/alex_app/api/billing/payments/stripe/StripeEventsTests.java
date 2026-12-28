package fr.alex_app.api.billing.payments.stripe;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.billing.payments.PaymentEvent;
import fr.alex_app.api.billing.payments.PaymentEvent.Kind;
import tools.jackson.databind.json.JsonMapper;

/** §F8: Stripe's signature and events (API 2026-12-16.endive) in our vocabulary. */
class StripeEventsTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static PaymentEvent t(String json) {
        return StripeEvents.translate(JSON.readTree(json));
    }

    @Test
    void theSignatureIsCheckedWithItsTimestamp() {
        Instant now = Instant.ofEpochSecond(1_800_000_000);
        String body = "{\"id\":\"evt_1\"}";
        String good = "t=1800000000,v1=" + StripeProvider.hmac("whsec_x", "1800000000." + body);
        assertThat(StripeProvider.signatureValid(good, body, "whsec_x", now)).isTrue();
        assertThat(StripeProvider.signatureValid("t=1800000000,v1=00,v1=" + StripeProvider.hmac("whsec_x", "1800000000." + body),
                body, "whsec_x", now)).isTrue();
        assertThat(StripeProvider.signatureValid(good, body + " ", "whsec_x", now)).isFalse();
        assertThat(StripeProvider.signatureValid(good, body, "whsec_y", now)).isFalse();
        assertThat(StripeProvider.signatureValid(good, body, "whsec_x", now.plusSeconds(301))).isFalse();
        assertThat(StripeProvider.signatureValid(null, body, "whsec_x", now)).isFalse();
        assertThat(StripeProvider.signatureValid("v1=abc", body, "whsec_x", now)).isFalse();
        assertThat(StripeProvider.signatureValid("t=abc,v1=abc", body, "whsec_x", now)).isFalse();
    }

    @Test
    void checkoutsOfOrders() {
        PaymentEvent paid = t("""
                {"id":"evt_1","type":"checkout.session.completed","livemode":false,"data":{"object":{"id":"cs_1",
                 "mode":"payment","payment_status":"paid","payment_intent":"pi_1","amount_total":6000,"currency":"eur",
                 "metadata":{"order_id":"o-1"}}}}""");
        assertThat(paid.kind()).isEqualTo(Kind.PAYMENT_SUCCEEDED);
        assertThat(paid.orderId()).isEqualTo("o-1");
        assertThat(paid.paymentId()).isEqualTo("pi_1");
        assertThat(paid.amountCents()).isEqualTo(6000);
        assertThat(paid.currency()).isEqualTo("EUR");
        assertThat(t("""
                {"id":"e","type":"checkout.session.completed","data":{"object":{"mode":"payment","payment_status":"unpaid",
                 "metadata":{"order_id":"o"}}}}""").kind()).isEqualTo(Kind.CHECKOUT_COMPLETED);
        assertThat(t("""
                {"id":"e","type":"checkout.session.completed","data":{"object":{"mode":"subscription","payment_status":"paid"}}}""")
                .kind()).isEqualTo(Kind.IGNORED);
        assertThat(t("""
                {"id":"e","type":"checkout.session.expired","data":{"object":{"mode":"payment","metadata":{"order_id":"o"}}}}""")
                .kind()).isEqualTo(Kind.CHECKOUT_EXPIRED);
        assertThat(t("""
                {"id":"e","type":"checkout.session.async_payment_failed","data":{"object":{"mode":"payment"}}}""").kind())
                .isEqualTo(Kind.PAYMENT_FAILED);
    }

    @Test
    void aCancellationAskedInThePortal() {
        String update = """
                {"id":"e","type":"customer.subscription.updated","data":{"object":{"id":"sub_1","status":"active",
                 "cancel_at_period_end":%s,"cancel_at":%s,"metadata":{"subscription_row":"r-1"},"items":{"data":[]}},
                 "previous_attributes":%s}}""";
        PaymentEvent asked = t(update.formatted("true", "null", "{\"cancel_at_period_end\":false}"));
        assertThat(asked.kind()).isEqualTo(Kind.CANCEL_SCHEDULED);
        assertThat(asked.subscriptionId()).isEqualTo("sub_1");
        assertThat(t(update.formatted("false", "1800000000", "{\"cancel_at\":null}")).kind())
                .isEqualTo(Kind.CANCEL_SCHEDULED);
        assertThat(t(update.formatted("false", "null", "{\"cancel_at_period_end\":true}")).kind())
                .isEqualTo(Kind.CANCEL_REVOKED);
        // another change of the subscription (its card, its metadata): nothing
        assertThat(t(update.formatted("true", "null", "{\"default_payment_method\":\"pm_0\"}")).kind())
                .isEqualTo(Kind.IGNORED);
    }

    @Test
    void subscriptionsInvoicesRefundsDisputes() {
        PaymentEvent trial = t("""
                {"id":"e","type":"customer.subscription.created","livemode":true,"data":{"object":{"id":"sub_1",
                 "status":"trialing","trial_end":1800000000,"metadata":{"subscription_row":"r-1","price_id":"p-1"},
                 "items":{"data":[{"current_period_start":1790000000,"current_period_end":1800000000}]}}}}""");
        assertThat(trial.kind()).isEqualTo(Kind.TRIAL_STARTED);
        assertThat(trial.livemode()).isTrue();
        assertThat(trial.subscriptionId()).isEqualTo("sub_1");
        assertThat(trial.orderId()).isEqualTo("r-1");
        assertThat(trial.trialEnd()).isEqualTo(Instant.ofEpochSecond(1_800_000_000));
        assertThat(t("""
                {"id":"e","type":"customer.subscription.created","data":{"object":{"status":"incomplete"}}}""").kind())
                .isEqualTo(Kind.IGNORED);

        String invoice = """
                {"id":"e","type":"invoice.paid","data":{"object":{"billing_reason":"%s","amount_paid":%d,"currency":"eur",
                 "hosted_invoice_url":"https://invoice.stripe.com/i/x",
                 "parent":{"subscription_details":{"subscription":"sub_1","metadata":{"subscription_row":"r-1","price_id":"p-2"}}},
                 "lines":{"data":[{"period":{"start":1,"end":2},"parent":{"subscription_item_details":{"proration":true}}},
                                  {"period":{"start":1800000000,"end":1802678400},"parent":{"subscription_item_details":{"proration":false}}}]}}}}""";
        PaymentEvent renewed = t(invoice.formatted("subscription_cycle", 2280));
        assertThat(renewed.kind()).isEqualTo(Kind.RENEWED);
        assertThat(renewed.subscriptionId()).isEqualTo("sub_1");
        assertThat(renewed.priceId()).isEqualTo("p-2");
        assertThat(renewed.periodStart()).isEqualTo(Instant.ofEpochSecond(1_800_000_000));
        assertThat(t(invoice.formatted("subscription_create", 2280)).kind()).isEqualTo(Kind.SUBSCRIPTION_ACTIVATED);
        assertThat(t(invoice.formatted("subscription_create", 0)).kind()).isEqualTo(Kind.IGNORED);
        assertThat(t(invoice.formatted("subscription_update", 3600)).kind()).isEqualTo(Kind.CHANGED);
        assertThat(t(invoice.formatted("manual", 100)).kind()).isEqualTo(Kind.IGNORED);
        PaymentEvent action = t(invoice.replace("invoice.paid", "invoice.payment_action_required").formatted("subscription_cycle", 0));
        assertThat(action.kind()).isEqualTo(Kind.PAYMENT_ACTION_REQUIRED);
        assertThat(action.link()).isEqualTo("https://invoice.stripe.com/i/x");
        assertThat(t(invoice.replace("invoice.paid", "invoice.payment_failed").formatted("subscription_cycle", 0)).kind())
                .isEqualTo(Kind.PAST_DUE);

        PaymentEvent refund = t("""
                {"id":"e","type":"charge.refunded","data":{"object":{"payment_intent":"pi_1","amount_refunded":1000,"currency":"eur"}}}""");
        assertThat(refund.kind()).isEqualTo(Kind.REFUNDED);
        assertThat(refund.paymentId()).isEqualTo("pi_1");
        assertThat(refund.amountCents()).isEqualTo(1000);
        assertThat(t("""
                {"id":"e","type":"charge.dispute.closed","data":{"object":{"payment_intent":"pi_1","status":"lost"}}}""")
                .kind()).isEqualTo(Kind.DISPUTE_LOST);
        assertThat(t("""
                {"id":"e","type":"charge.dispute.closed","data":{"object":{"payment_intent":{"id":"pi_9"},"status":"won"}}}""")
                .paymentId()).isEqualTo("pi_9");
        assertThat(t("""
                {"id":"e","type":"charge.dispute.closed","data":{"object":{"status":"warning_closed"}}}""").kind())
                .isEqualTo(Kind.IGNORED);
        assertThat(t("""
                {"id":"e","type":"customer.updated","data":{"object":{}}}""").kind()).isEqualTo(Kind.IGNORED);
        assertThat(t("""
                {"id":"e","type":"customer.subscription.deleted","data":{"object":{"id":"sub_1","metadata":{}}}}""").kind())
                .isEqualTo(Kind.CANCELED);
    }
}
