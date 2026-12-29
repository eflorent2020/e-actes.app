package fr.alex_app.api.billing.payments.stripe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** The profile's free address as Stripe's customer fields (StripeProvider#address). */
class StripeAddressTests {

    @Test
    void theLastLineGivesThePostalCodeAndTheCity() {
        assertThat(StripeProvider.address("4 rue de la République\nBâtiment B\n69002 Lyon")).containsExactly(
                Map.entry("line1", "4 rue de la République"), Map.entry("line2", "Bâtiment B"),
                Map.entry("postal_code", "69002"), Map.entry("city", "Lyon"), Map.entry("country", "FR"));
        assertThat(StripeProvider.address("  12 quai Saint-Antoine \n\n 69002   LYON CEDEX 02 "))
                .containsEntry("line1", "12 quai Saint-Antoine").containsEntry("postal_code", "69002")
                .containsEntry("city", "LYON CEDEX 02").doesNotContainKey("line2");
    }

    @Test
    void withoutAPostalCodeTheLinesOnly() {
        assertThat(StripeProvider.address("4 rue\nLyon")).containsExactly(Map.entry("line1", "4 rue"),
                Map.entry("line2", "Lyon"), Map.entry("country", "FR"));
        assertThat(StripeProvider.address("  ")).isEmpty();
        assertThat(StripeProvider.address(null)).isEmpty();
    }
}
