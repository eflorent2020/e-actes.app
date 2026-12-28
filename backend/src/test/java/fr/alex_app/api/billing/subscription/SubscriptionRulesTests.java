package fr.alex_app.api.billing.subscription;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The prorated amount back to its amount excluding VAT (§F6.2). */
class SubscriptionRulesTests {

    @Test
    void theAmountExcludingVatGivesBackTheChargedTotal() {
        assertThat(SubscriptionService.htOf(3600, 2000)).isEqualTo(3000);
        for (int ttc = 1; ttc < 5000; ttc++) {
            int ht = SubscriptionService.htOf(ttc, 2000);
            int vat = (int) ((ht * 2000L + 5_000) / 10_000);
            if (ht + vat != ttc) {
                // some totals have no exact split at 20 %: the nearest one
                assertThat(Math.abs(ht + vat - ttc)).isLessThanOrEqualTo(1);
            }
        }
    }
}
