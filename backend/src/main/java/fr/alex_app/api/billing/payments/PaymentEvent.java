package fr.alex_app.api.billing.payments;

import java.time.Instant;

/**
 * A provider's event, translated by its adapter into the only vocabulary the rest of the code knows
 * (CONCEPTION-facturation.md §F8). Identifiers are the provider's (checkout session, payment, subscription) plus our
 * own (order, user, price) carried as metadata.
 */
public record PaymentEvent(String eventId, String type, Kind kind, boolean livemode, String checkoutId,
        String paymentId, String subscriptionId, String orderId, String userId, String priceId, Long amountCents,
        String currency, Instant periodStart, Instant periodEnd, Instant trialEnd, String link) {

    public enum Kind {
        CHECKOUT_COMPLETED, PAYMENT_SUCCEEDED, PAYMENT_FAILED, CHECKOUT_EXPIRED, REFUNDED, DISPUTE_OPENED,
        DISPUTE_WON, DISPUTE_LOST, TRIAL_STARTED, SUBSCRIPTION_ACTIVATED, RENEWED, CHANGED, PAST_DUE, CANCELED,
        PAYMENT_ACTION_REQUIRED, PAYMENT_PROCESSING, CANCEL_SCHEDULED, CANCEL_REVOKED, IGNORED
    }
}
