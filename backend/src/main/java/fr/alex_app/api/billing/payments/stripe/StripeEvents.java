package fr.alex_app.api.billing.payments.stripe;

import java.time.Instant;
import java.util.List;

import fr.alex_app.api.billing.payments.PaymentEvent;
import fr.alex_app.api.billing.payments.PaymentEvent.Kind;
import tools.jackson.databind.JsonNode;

/**
 * Stripe's events (API version {@link StripeProvider#API_VERSION}) translated into the normalized ones
 * (CONCEPTION-facturation.md §F8). Our identifiers travel in metadata: `order_id` (Checkout and its payment
 * intent), `subscription_row` and `price_id` (the subscription, copied on its invoices). Stripe's invoices and
 * receipts mean nothing here, except as the vehicle of a subscription's payment. (pure, tested)
 */
final class StripeEvents {

    /** The event types the webhook endpoint must send (checked by the health check). */
    static final List<String> REQUIRED = List.of("checkout.session.completed", "checkout.session.expired",
            "checkout.session.async_payment_succeeded", "checkout.session.async_payment_failed",
            "customer.subscription.created", "customer.subscription.updated", "customer.subscription.deleted", "invoice.paid",
            "invoice.payment_failed", "invoice.payment_action_required", "charge.refunded",
            "charge.dispute.created", "charge.dispute.closed", "payment_intent.processing");

    private StripeEvents() {
    }

    static PaymentEvent translate(JsonNode e) {
        String type = e.path("type").asString();
        JsonNode o = e.path("data").path("object");
        boolean live = e.path("livemode").asBoolean(false);
        String id = e.path("id").asString();
        return switch (type) {
            case "checkout.session.completed" -> checkout(id, type, live, o,
                    "paid".equals(o.path("payment_status").asString()) ? Kind.PAYMENT_SUCCEEDED : Kind.CHECKOUT_COMPLETED);
            case "checkout.session.async_payment_succeeded" -> checkout(id, type, live, o, Kind.PAYMENT_SUCCEEDED);
            case "checkout.session.async_payment_failed" -> checkout(id, type, live, o, Kind.PAYMENT_FAILED);
            case "checkout.session.expired" -> checkout(id, type, live, o, Kind.CHECKOUT_EXPIRED);
            case "payment_intent.processing" -> o.path("metadata").path("order_id").isString()
                    ? event(id, type, Kind.PAYMENT_PROCESSING, live, null, o.path("id").asString(), null,
                            text(o.path("metadata"), "order_id"), null, o.path("amount").asLong(), o)
                    : ignored(id, type, live);
            case "customer.subscription.created" -> "trialing".equals(o.path("status").asString())
                    ? subscription(id, type, Kind.TRIAL_STARTED, live, o)
                    : ignored(id, type, live); // a paid start is its invoice.paid
            case "customer.subscription.updated" -> cancellation(id, type, live, o, e.path("data").path("previous_attributes"));
            case "customer.subscription.deleted" -> subscription(id, type, Kind.CANCELED, live, o);
            case "invoice.paid" -> invoicePaid(id, type, live, o);
            case "invoice.payment_failed" -> invoice(id, type, Kind.PAST_DUE, live, o);
            case "invoice.payment_action_required" -> invoice(id, type, Kind.PAYMENT_ACTION_REQUIRED, live, o);
            case "charge.refunded" -> event(id, type, Kind.REFUNDED, live, null, text(o, "payment_intent"), null,
                    text(o.path("metadata"), "order_id"), null, o.path("amount_refunded").asLong(), o);
            case "charge.dispute.created" -> dispute(id, type, Kind.DISPUTE_OPENED, live, o);
            case "charge.dispute.closed" -> switch (o.path("status").asString()) {
                case "won" -> dispute(id, type, Kind.DISPUTE_WON, live, o);
                case "lost" -> dispute(id, type, Kind.DISPUTE_LOST, live, o);
                default -> ignored(id, type, live);
            };
            default -> ignored(id, type, live);
        };
    }

    private static PaymentEvent checkout(String id, String type, boolean live, JsonNode o, Kind kind) {
        if ("subscription".equals(o.path("mode").asString())) {
            return ignored(id, type, live); // the subscription's own events follow
        }
        return event(id, type, kind, live, o.path("id").asString(), text(o, "payment_intent"), null,
                text(o.path("metadata"), "order_id"), null, o.path("amount_total").asLong(), o);
    }

    /** The first paid invoice activates (after a trial too), the next ones renew, an upgrade's proration changes. */
    private static PaymentEvent invoicePaid(String id, String type, boolean live, JsonNode o) {
        String reason = o.path("billing_reason").asString();
        if (o.path("amount_paid").asLong() == 0 && !"subscription_update".equals(reason)) {
            return ignored(id, type, live); // the trial's 0 € invoice: nothing is sold
        }
        Kind kind = switch (reason) {
            case "subscription_create" -> Kind.SUBSCRIPTION_ACTIVATED;
            case "subscription_cycle" -> Kind.RENEWED;
            case "subscription_update" -> Kind.CHANGED;
            default -> Kind.IGNORED;
        };
        return kind == Kind.IGNORED ? ignored(id, type, live) : invoice(id, type, kind, live, o);
    }

    private static PaymentEvent invoice(String id, String type, Kind kind, boolean live, JsonNode o) {
        JsonNode details = o.path("parent").path("subscription_details");
        JsonNode meta = details.path("metadata");
        JsonNode period = periodLine(o);
        return new PaymentEvent(id, type, kind, live, null, null, text(details, "subscription"),
                text(meta, "subscription_row"), text(meta, "user_id"), text(meta, "price_id"),
                o.path("amount_paid").asLong(), currency(o), epoch(period, "start"), epoch(period, "end"), null,
                text(o, "hosted_invoice_url"));
    }

    /** The subscription line's period (not a proration line's). */
    private static JsonNode periodLine(JsonNode invoice) {
        JsonNode fallback = null;
        for (JsonNode line : invoice.path("lines").path("data")) {
            boolean proration = line.path("parent").path("subscription_item_details").path("proration").asBoolean(false);
            if (!proration) {
                return line.path("period");
            }
            fallback = line.path("period");
        }
        return fallback == null ? invoice.path("period") : fallback;
    }

    private static PaymentEvent subscription(String id, String type, Kind kind, boolean live, JsonNode o) {
        JsonNode meta = o.path("metadata");
        JsonNode item = o.path("items").path("data").path(0);
        return new PaymentEvent(id, type, kind, live, null, null, o.path("id").asString(), text(meta, "subscription_row"),
                text(meta, "user_id"), text(meta, "price_id"), null, "EUR", epoch(item, "current_period_start"),
                epoch(item, "current_period_end"), epoch(o, "trial_end"), null);
    }

    /**
     * A cancellation asked (or withdrawn) in the customer portal: the subscription ends at the period's end. Only an
     * update that changed `cancel_at_period_end` or `cancel_at` counts; the others are ignored.
     */
    private static PaymentEvent cancellation(String id, String type, boolean live, JsonNode o, JsonNode previous) {
        if (!previous.has("cancel_at_period_end") && !previous.has("cancel_at")) {
            return ignored(id, type, live);
        }
        boolean scheduled = o.path("cancel_at_period_end").asBoolean(false)
                || (o.has("cancel_at") && !o.path("cancel_at").isNull());
        return subscription(id, type, scheduled ? Kind.CANCEL_SCHEDULED : Kind.CANCEL_REVOKED, live, o);
    }

    private static PaymentEvent dispute(String id, String type, Kind kind, boolean live, JsonNode o) {
        return event(id, type, kind, live, null, text(o, "payment_intent"), null, null, null, o.path("amount").asLong(), o);
    }

    private static PaymentEvent event(String id, String type, Kind kind, boolean live, String checkout, String payment,
            String subscription, String order, String price, Long amount, JsonNode o) {
        return new PaymentEvent(id, type, kind, live, checkout, payment, subscription, order, null, price, amount,
                currency(o), null, null, null, null);
    }

    private static PaymentEvent ignored(String id, String type, boolean live) {
        return new PaymentEvent(id, type, Kind.IGNORED, live, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }

    private static String currency(JsonNode o) {
        String c = o.path("currency").asString(null);
        return c == null ? "EUR" : c.toUpperCase(java.util.Locale.ROOT);
    }

    private static String text(JsonNode o, String field) {
        JsonNode v = o.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        if (v.isObject()) {
            return v.path("id").asString(null); // an expanded object
        }
        String s = v.asString();
        return s.isEmpty() ? null : s;
    }

    private static Instant epoch(JsonNode o, String field) {
        JsonNode v = o.get(field);
        return v == null || v.isNull() || !v.isNumber() ? null : Instant.ofEpochSecond(v.asLong());
    }
}
