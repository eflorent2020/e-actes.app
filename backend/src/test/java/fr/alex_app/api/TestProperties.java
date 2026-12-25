package fr.alex_app.api;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import fr.alex_app.api.config.AlexProperties;

/** The production defaults of application.yml, for unit tests that build components by hand. */
public final class TestProperties {

    private TestProperties() {
    }

    public static AlexProperties get() {
        return new AlexProperties("test", URI.create("https://www.test"),
                new AlexProperties.Session("__Host-alex_session", true, Duration.ofDays(30)),
                new AlexProperties.Mail("disabled", "x <no-reply@test>", "", URI.create("https://resend.test")),
                new AlexProperties.OAuth("https://api.test", "https://www.test/autoriser",
                        List.of(new AlexProperties.OAuth.Client("eactes-desktop", "e-actes Desktop", true, false,
                                        List.of("https://ocr.alex-app.fr", "https://mcp.alex-app.fr")),
                                new AlexProperties.OAuth.Client("eactes-assistant", "Assistant IA (Claudian, Claude Code…)", false, true,
                                        List.of("https://mcp.alex-app.fr"))),
                        Duration.ofMinutes(5), Duration.ofSeconds(60), Duration.ofDays(14),
                        Duration.ofDays(90), Duration.ofHours(24),
                        List.of(new AlexProperties.OAuth.Resource("https://ocr.alex-app.fr", "ocr:convert",
                                List.of("CUSTOMER", "FREEBIE"), List.of()),
                                new AlexProperties.OAuth.Resource("https://mcp.alex-app.fr", "mcp:tools",
                                        List.of("CUSTOMER", "FREEBIE"), List.of("https://mcp.alex-app.fr/mcp")))),
                new AlexProperties.RateLimit(true));
    }
}
