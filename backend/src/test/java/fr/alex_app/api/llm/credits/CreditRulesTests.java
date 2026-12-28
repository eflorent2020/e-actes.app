package fr.alex_app.api.llm.credits;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** §20.4: the credits of a refunded share, the plans a top-up is open to. */
class CreditRulesTests {

    @Test
    void aRefundedShareTakesTheSameShareOfCreditsRoundedUp() {
        assertThat(LlmCreditsFulfillment.refundCredits(50_000_000, 3000, 6000)).isEqualTo(25_000_000);
        assertThat(LlmCreditsFulfillment.refundCredits(10, 1, 3)).isEqualTo(4);
        assertThat(LlmCreditsFulfillment.refundCredits(10, 9000, 6000)).isEqualTo(10);
        assertThat(LlmCreditsFulfillment.refundCredits(10, 1, 0)).isEqualTo(10);
    }

    @Test
    void anEmptyListOpensTheTopUpToEveryPlan() {
        assertThat(LlmCreditsFulfillment.allowed(null, "essentiel")).isTrue();
        assertThat(LlmCreditsFulfillment.allowed(List.of(), "essentiel")).isTrue();
        assertThat(LlmCreditsFulfillment.allowed(List.of("cabinet"), "essentiel")).isFalse();
        assertThat(LlmCreditsFulfillment.allowed(List.of("essentiel"), "essentiel")).isTrue();
    }
}
