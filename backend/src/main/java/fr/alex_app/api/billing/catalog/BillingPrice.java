package fr.alex_app.api.billing.catalog;

import java.time.Instant;
import java.util.UUID;

/** A price of a product (§F2): never changed once used; a new tariff is a new price. Amounts excluding VAT. */
public record BillingPrice(UUID id, UUID productId, int amountHtCents, int vatRateBp, String currency,
        Interval billingInterval, String externalPriceRef, int trialDays, boolean trialRequiresPaymentMethod,
        boolean active, Instant createdAt) {

    public enum Interval {
        NONE, MONTH, YEAR
    }

    /** VAT rounded half up to the cent. (pure, tested) */
    public int vatCents() {
        return (int) ((amountHtCents * (long) vatRateBp + 5_000) / 10_000);
    }
}
