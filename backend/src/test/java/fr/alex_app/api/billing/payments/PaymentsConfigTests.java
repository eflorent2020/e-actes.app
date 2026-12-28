package fr.alex_app.api.billing.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.billing.BillingProperties;

/** The fake provider (pays without money) is refused unless allowed: never in production. */
class PaymentsConfigTests {

    @Test
    void theFakeProviderNeedsToBeAllowed() {
        BillingProperties refused = new BillingProperties("fake", null, null, null, false, null, null);
        assertThatThrownBy(() -> PaymentsConfig.build(refused, refused.liveChannel(), null, null, null, "https://x/api"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ALEX_PAYMENT_FAKE_ALLOWED");
        BillingProperties allowed = new BillingProperties("fake", null, null, null, true, null, null);
        assertThat(PaymentsConfig.build(allowed, allowed.liveChannel(), null, null, null, "https://x/api"))
                .isInstanceOf(FakeProvider.class);
        BillingProperties off = new BillingProperties("disabled", null, null, null, false, null, null);
        assertThat(PaymentsConfig.build(off, off.liveChannel(), null, null, null, "https://x/api")).isNull();
    }
}
