package fr.alex_app.api.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** The version a purchase must accept is the one the site publishes (frontmatter of conditions-generales.md). */
class BillingTermsTests {

    @Test
    void theVersionInForceIsThePublishedOne() throws Exception {
        Path text = Path.of("..", "frontend", "src", "content", "conditions-generales.md");
        assertThat(text).exists();
        assertThat(Files.readString(text)).contains("version: '" + BillingTerms.VERSION + "'");
    }
}
