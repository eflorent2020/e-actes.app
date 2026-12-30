package fr.alex_app.api.config;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Everything under `alex:` in application.yml (values from the environment in production). */
@ConfigurationProperties("alex")
public record AlexProperties(
        String version,
        /** The site, for links in emails: https://www.alex-app.fr */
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
            /** https://api.alex-app.fr; the token endpoint is issuer + /oauth/token (DPoP htu). */
            String issuer,
            String authorizationEndpoint,
            /** The registered public clients: the desktop app (DPoP) and MCP assistants (bearer, mcp only). */
            List<Client> clients,
            Duration accessTokenTtl,
            Duration codeTtl,
            Duration refreshIdleTtl,
            /** A device (grant) expires after this long unused; each refresh pushes it forward. */
            Duration grantIdleTtl,
            Duration keyRotation,
            List<Resource> resources) {

        /**
         * A service a client can get tokens for: its audience URI, its scope, the roles allowed, and other URIs that
         * name it in a `resource` parameter (MCP clients send the endpoint, e.g. https://mcp.alex-app.fr/mcp).
         */
        public record Resource(String uri, String scope, List<String> roles, List<String> aliases) {

            public Resource {
                aliases = aliases == null ? List.of() : List.copyOf(aliases);
            }

            boolean names(String candidate) {
                return uri.equals(candidate) || aliases.contains(candidate);
            }
        }

        /**
         * A public client (no secret). `dpop`: tokens are DPoP-bound and every token request carries a proof
         * (desktop app); false: bearer tokens (MCP assistants such as Claude Code, which cannot sign a proof per request). `localhost`:
         * `http://localhost:<port>/callback` is accepted besides 127.0.0.1 / [::1]. `resources`: what it may ask for,
         * the first one being the default when it names none.
         */
        public record Client(String id, String name, boolean dpop, boolean localhost, List<String> resources) {

            public Client {
                resources = List.copyOf(resources);
            }
        }

        public Client client(String id) {
            return id == null ? null : clients.stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
        }

        public String tokenEndpoint() {
            return issuer + "/oauth/token";
        }

        /** The resource named by `uri` (its URI or an alias), or null. */
        public Resource resource(String uri) {
            return uri == null ? null : resources.stream().filter(r -> r.names(uri)).findFirst().orElse(null);
        }
    }

    public record RateLimit(boolean enabled) {
    }
}
