package fr.alex_app.api.billing.fulfillment;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.entitlement.Entitlement;

/**
 * What a product does once paid or granted (CONCEPTION-facturation.md §F3), implemented by the business modules
 * (billing knows no tokens, models nor backups). Called inside the transaction of the payment event: an exception
 * rolls everything back and the event is marked FAILED (the provider sends it again).
 */
public interface Fulfillment {

    /** A one-off order, as paid (product and its config frozen at purchase time). */
    /** `livemode` false: bought on the test channel, by a billing tester (its emails say so). */
    record Order(UUID id, UUID userId, BillingProduct product, Map<String, Object> productSnapshot, int amountHtCents,
            int totalCents, int refundedCents, Instant paidAt, boolean livemode) {
    }

    /** A subscription and the period concerned. */
    record Subscription(UUID id, UUID userId, BillingProduct product, UUID priceId, Instant periodStart,
            Instant periodEnd, Instant trialEnd) {
    }

    enum DisputeState {
        OPENED, WON, LOST
    }

    /** "ROLE", "LLM_ALLOWANCE", "LLM_CREDITS", "BACKUP_QUOTA". */
    String code();

    /** Checks the product's `config` for this fulfillment; returns the problems (empty = fine). */
    default List<String> validateConfig(BillingProduct product) {
        return List.of();
    }

    /** Why this account may not buy the product now (null: it may), e.g. a top-up outside its AI plan. */
    default String refusal(BillingProduct product, UUID userId) {
        return null;
    }

    default void onAdminGrant(BillingProduct product, List<Entitlement> rows) {
    }

    default void onAdminGrantEnded(BillingProduct product, List<Entitlement> rows) {
    }

    default void onOrderPaid(Order order) {
    }

    /** `refundedCents` is this refund's amount (not the cumulated one); `forced` allows going beyond what remains. */
    default void onOrderRefunded(Order order, int refundedCents, boolean forced) {
    }

    default void onDispute(Order order, DisputeState state) {
    }

    default void onTrialStarted(Subscription s) {
    }

    default void onSubscriptionStarted(Subscription s) {
    }

    default void onSubscriptionRenewed(Subscription s) {
    }

    /** Called on the union of both products' fulfillments; each compares `from` and `to`. */
    default void onSubscriptionChanged(Subscription s, BillingProduct from, BillingProduct to) {
    }

    default void onSubscriptionEnded(Subscription s) {
    }
}
