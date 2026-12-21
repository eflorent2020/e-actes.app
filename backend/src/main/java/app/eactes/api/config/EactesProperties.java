package app.eactes.api.config;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Everything under `eactes:` in application.yml (values from the environment in production). */
@ConfigurationProperties("eactes")
public record EactesProperties(
        String version,
        /** The site, for links in emails: https://www.e-actes.app */
        URI publicUrl,
        Session session,
        Mail mail,
        OAuth oauth,
        RateLimit rateLimit) {

    public record Session(String cookieName, boolean secure, Duration ttl) {
    }

    /**
     * mode: `resend` (production), `log` (local development only: prints whole emails, links included, to the
     * log) or `disabled` (emails stay queued; tests).
     */
    public record Mail(String mode, String from, String resendApiKey, URI resendUrl) {
    }

    public record OAuth(
            /** https://api.e-actes.app; the token endpoint is issuer + /oauth/token (DPoP htu). */
            String issuer,
            String authorizationEndpoint,
            String clientId,
            String clientName,
            Duration accessTokenTtl,
            Duration codeTtl,
            Duration refreshIdleTtl,
            Duration grantMaxTtl,
            Duration keyRotation,
            List<Resource> resources) {

        /** A service the desktop app can get tokens for: its audience URI, its scope, the roles allowed. */
        public record Resource(String uri, String scope, List<String> roles) {
        }

        public String tokenEndpoint() {
            return issuer + "/oauth/token";
        }

        public Resource resource(String uri) {
            return resources.stream().filter(r -> r.uri().equals(uri)).findFirst().orElse(null);
        }
    }

    public record RateLimit(boolean enabled) {
    }
}
