package fr.alex_app.api.billing.payments;

import java.time.Instant;
import java.util.Map;

/**
 * The payment provider port (CONCEPTION-facturation.md §F8): one adapter per provider (FakeProvider now,
 * StripeProvider later). Billing calls it out, and hands it the raw webhooks to verify and translate.
 */
public interface PaymentProvider {

    /** "STRIPE", "STRIPE_TEST", "FAKE", "FAKE_TEST": stored with every order, subscription, customer and event. */
    String code();

    /** The live channel (every account) or the test channel (the billing testers). */
    boolean live();

    /** A price of our catalogue, as the provider must hold it (amount VAT included). */
    record PriceSpec(String productCode, String productName, String priceId, String interval, int amountHtCents,
            int vatRateBp, int amountTtcCents) {
    }

    /**
     * The provider's price of `spec`: found again by its lookup key (`alex-<price id>`), or created now with its
     * product (identifier = the product's code). Idempotent.
     */
    String ensurePrice(PriceSpec spec);

    /** The price is no longer sold: archived at the provider (its subscriptions go on). */
    void archivePrice(String externalPriceRef);

    /** A customer at the provider for this account (created or updated with the billing identity). */
    String upsertCustomer(String existingId, String email, Map<String, Object> billing);

    record Checkout(String checkoutId, String url, Instant expiresAt) {
    }

    /** The provider's payment page of a one-off order (idempotency key = order id). */
    Checkout createCheckout(String orderId, String customerId, String externalPriceRef, int amountTtcCents,
            String description, String successUrl, String cancelUrl);

    /** The provider's subscription page; with a trial of `trialDays`, a payment method collected first. */
    Checkout createSubscriptionCheckout(String subscriptionRowId, String userId, String customerId,
            String priceId, String externalPriceRef, int amountTtcCents, int trialDays, boolean requirePaymentMethod,
            String successUrl, String cancelUrl);

    /** A change now: an upgrade with the provider's prorated amount charged at once, or (trial) without proration. */
    void changeSubscription(String subscriptionId, String newPriceId, String externalPriceRef, int newAmountTtcCents,
            boolean prorate);

    /** A downgrade at the end of the period (`at`), or none (`newPriceId` null cancels a scheduled change). */
    void scheduleChange(String subscriptionId, String newPriceId, String externalPriceRef, int newAmountTtcCents,
            Instant at);

    /** The trial ends later (admin). */
    void extendTrial(String subscriptionId, Instant newEnd);

    void cancelSubscription(String subscriptionId, boolean atPeriodEnd);

    /** The provider's customer portal (payment methods, cancellation). */
    String portalUrl(String customerId, String returnUrl);

    void refund(String paymentId, int amountCents);

    /** Checks the raw webhook's signature and translates it; throws SecurityException when it does not verify. */
    PaymentEvent verify(String rawBody, Map<String, String> headers);

    /** Translates an event already trusted (read again from the provider's API, or stored after its verification). */
    PaymentEvent translate(String rawBody);

    /** Reads an event again at the provider (admin replay). */
    String fetchEvent(String eventId);

    /** Amount, currency, interval, trial, VAT behaviour of a price at the provider; empty map if unknown. */
    Map<String, Object> checkPrice(String externalPriceRef);

    /** Key valid, webhook endpoint declared with the right types. */
    Map<String, Object> healthCheck();
}
