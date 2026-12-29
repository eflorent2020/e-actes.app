package fr.alex_app.api.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.common.ApiException;

/**
 * The billing rules are three regular expressions and a checksum (AGENT.md: regex means tested). Every case says
 * which field and why, because the site prints that reason under the box.
 */
class BillingRulesTests {

    /** A SIREN whose Luhn key holds, used everywhere below. */
    private static final String SIREN = "123456782";

    @Test
    void luhnKeepsValidNumbersAndCatchesATypedDigit() {
        assertThat(BillingRules.luhn(SIREN)).isTrue();
        assertThat(BillingRules.luhn("552032534")).isTrue();
        // one digit changed: 123456789 reads plausible but its key is wrong
        assertThat(BillingRules.luhn("123456789")).isFalse();
        assertThat(BillingRules.luhn("12345678")).isFalse();
    }

    @Test
    void aSirenIsNineDigitsWithOrWithoutSeparators() {
        assertThat(BillingRules.siren(SIREN)).isEqualTo(SIREN);
        assertThat(BillingRules.siren(" 123 456 782 ")).isEqualTo(SIREN);
        assertThat(BillingRules.siren("123.456.782")).isEqualTo(SIREN);
        assertThat(BillingRules.siren("123-456-782")).isEqualTo(SIREN);
        assertThat(rejected(() -> BillingRules.siren("123456789"))).containsEntry("siren", "INVALID_SIREN");
        assertThat(rejected(() -> BillingRules.siren("1234 5678"))).containsEntry("siren", "INVALID_SIREN");
        assertThat(rejected(() -> BillingRules.siren("12A456782"))).containsEntry("siren", "INVALID_SIREN");
        assertThat(rejected(() -> BillingRules.siren(""))).containsEntry("siren", "INVALID_SIREN");
    }

    @Test
    void aSiretIsItsOwnSirenExtendedByFiveDigits() {
        assertThat(BillingRules.siret("12345678210001", SIREN)).isEqualTo("12345678210001");
        assertThat(BillingRules.siret(" 123 456 782 10001 ", SIREN)).isEqualTo("12345678210001");
        assertThat(BillingRules.siret("", SIREN)).isNull();
        assertThat(BillingRules.siret("   ", SIREN)).isNull();
        assertThat(BillingRules.siret(null, SIREN)).isNull();
        // another cabinet's SIREN: the two boxes disagree, and an invoice would carry both
        assertThat(rejected(() -> BillingRules.siret("55203253410009", SIREN)))
                .containsEntry("siret", "SIRET_MISMATCH");
        assertThat(rejected(() -> BillingRules.siret("12345678", SIREN))).containsEntry("siret", "INVALID_SIRET");
        assertThat(rejected(() -> BillingRules.siret("12345678210002", SIREN)))
                .containsEntry("siret", "INVALID_SIRET");
    }

    @Test
    void vatNumberIsTheFrenchFormAndComesOutUpperCased() {
        assertThat(BillingRules.vatNumber("FR72123456782")).isEqualTo("FR72123456782");
        assertThat(BillingRules.vatNumber(" fr 72 123 456-782 ")).isEqualTo("FR72123456782");
        assertThat(BillingRules.vatNumber("")).isNull();
        assertThat(BillingRules.vatNumber("  ")).isNull();
        assertThat(BillingRules.vatNumber(null)).isNull();
        assertThat(rejected(() -> BillingRules.vatNumber("DE123456789"))).containsEntry("vatNumber", "INVALID_VAT");
        assertThat(rejected(() -> BillingRules.vatNumber("FR7212345678"))).containsEntry("vatNumber", "INVALID_VAT");
        assertThat(rejected(() -> BillingRules.vatNumber("123456782"))).containsEntry("vatNumber", "INVALID_VAT");
    }

    @Test
    void companyIsOneLineAndTheAddressIsCheckedFieldByField() {
        assertThat(BillingRules.company("  SCP   Florent\n& Associés  ")).isEqualTo("SCP Florent & Associés");
        assertThat(BillingRules.address(new AccountDtos.AddressRequest(" 18  rue\tde la Loi ", " ", " 75 007 ", " Paris ",
                null))).isEqualTo(new PostalAddress("18 rue de la Loi", null, "75007", "Paris", "FR"));
        assertThat(BillingRules.address(new AccountDtos.AddressRequest("Rue de la Loi 16", "Bte 3", "1000", "Bruxelles",
                "be"))).isEqualTo(new PostalAddress("Rue de la Loi 16", "Bte 3", "1000", "Bruxelles", "BE"));
        assertThat(rejected(() -> BillingRules.address(new AccountDtos.AddressRequest("1 rue", null, "7500", "Paris", "FR"))))
                .containsEntry("address.postalCode", "INVALID_POSTAL_CODE");
        assertThat(rejected(() -> BillingRules.address(new AccountDtos.AddressRequest("1 rue", null, "75001", "Paris",
                "F1")))).containsEntry("address.country", "INVALID");
    }

    /** field -> code of the rejection the call raised (VALIDATION_FAILED always carries exactly one). */
    private static Map<String, String> rejected(Runnable call) {
        try {
            call.run();
            throw new AssertionError("expected a rejection, nothing was thrown");
        } catch (ApiException e) {
            assertThat(e.code()).isEqualTo("VALIDATION_FAILED");
            assertThat(e.errors()).hasSize(1);
            return e.errors().stream()
                    .collect(Collectors.toMap(ApiException.FieldError::field, ApiException.FieldError::code));
        }
    }
}
