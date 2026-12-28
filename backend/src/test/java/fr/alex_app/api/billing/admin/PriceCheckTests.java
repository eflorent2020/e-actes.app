package fr.alex_app.api.billing.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.billing.catalog.BillingPrice;

/** §F13: our price against the provider's. */
class PriceCheckTests {

    private static BillingPrice price(String ref) {
        return new BillingPrice(UUID.randomUUID(), UUID.randomUUID(), 4900, 2000, "EUR", BillingPrice.Interval.MONTH, ref,
                null, 90, true, true, Instant.now());
    }

    @Test
    void differencesAreListed() {
        assertThat(PriceCheck.differences(price(null), null, Map.of())).containsExactly("externalPriceRef: none");
        assertThat(PriceCheck.differences(price("p"), "p", Map.of())).containsExactly("provider: unknown price");
        assertThat(PriceCheck.differences(price("p"), "p", Map.of("amountTtcCents", 5880, "currency", "eur",
                "interval", "MONTH", "active", true))).isEmpty();
        assertThat(PriceCheck.differences(price("p"), "p", Map.of("amountTtcCents", 4900, "active", false))).hasSize(2);
    }
}
