package fr.alex_app.api.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** A typed block read as fields (the seller's address) and the printed lines. */
class PostalAddressTests {

    @Test
    void theLastLineGivesThePostalCodeAndTheCity() {
        assertThat(PostalAddress.parse("4 rue de la République\nBâtiment B\n 69002   Lyon "))
                .isEqualTo(new PostalAddress("4 rue de la République", "Bâtiment B", "69002", "Lyon", "FR"));
        assertThat(PostalAddress.parse("4 rue\nLyon")).isEqualTo(new PostalAddress("4 rue", "Lyon", null, null, "FR"));
    }

    @Test
    void printedLinesWithTheCountryOnlyAbroad() {
        assertThat(new PostalAddress("4 rue", null, "69002", "Lyon", "FR").lines()).containsExactly("4 rue", "69002 Lyon");
        assertThat(new PostalAddress("Rue 16", "Bte 3", "1000", "Bruxelles", "BE").lines())
                .containsExactly("Rue 16", "Bte 3", "1000 Bruxelles", "BE");
    }
}
