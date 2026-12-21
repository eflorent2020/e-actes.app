package app.eactes.api;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import app.eactes.api.config.EactesProperties;

/** The production defaults of application.yml, for unit tests that build components by hand. */
public final class TestProperties {

    private TestProperties() {
    }

    public static EactesProperties get() {
        return new EactesProperties("test", URI.create("https://www.test"),
                new EactesProperties.Session("__Host-eactes_session", true, Duration.ofDays(30)),
                new EactesProperties.Mail("disabled", "x <no-reply@test>", "", URI.create("https://resend.test")),
                new EactesProperties.OAuth("https://api.test", "https://www.test/autoriser", "eactes-desktop",
                        "e-actes Desktop", Duration.ofMinutes(5), Duration.ofSeconds(60), Duration.ofDays(14),
                        Duration.ofDays(90), Duration.ofHours(24),
                        List.of(new EactesProperties.OAuth.Resource("https://ocr.e-actes.app", "ocr:convert",
                                List.of("CUSTOMER", "FREEBIE")))),
                new EactesProperties.RateLimit(true));
    }
}
