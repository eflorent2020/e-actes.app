package fr.alex_app.api.llm.routing;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.llm.LlmSettings;
import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;
import fr.alex_app.api.llm.config.LlmConfig.ProviderKey;
import fr.alex_app.api.llm.config.LlmConfigRepository;
import fr.alex_app.api.llm.config.LlmSecretBox;
import fr.alex_app.api.llm.config.UpstreamUrlGuard;
import fr.alex_app.api.llm.proxy.RequestSanitizer;
import fr.alex_app.api.llm.proxy.RequestSanitizer.ClientRequest;
import fr.alex_app.api.llm.proxy.UpstreamClient;
import fr.alex_app.api.llm.proxy.UpstreamClient.Opened;
import fr.alex_app.api.llm.proxy.UpstreamClient.UpstreamUnreachable;
import fr.alex_app.api.llm.routing.RoutePlanner.Candidate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The attempts of one request (CONCEPTION-model-router.md §5.5, §5.6), all before any byte reaches the client:
 * key refused (401/403) or saturated (429) → next key of the same route; provider down (connection, 5xx, no headers
 * in time for a stream) → next route; the client's own error (other 4xx) → relayed as is; a non-streamed request
 * that times out → 504 without failover.
 */
@Component
public class FailoverExecutor {

    private static final Logger log = LoggerFactory.getLogger(FailoverExecutor.class);

    /** The attempt that answered: route, key, what was sent, the open answer. */
    public record Success(Candidate candidate, ProviderKey key, RequestSanitizer.Upstream sent, Opened response,
            int attempts, String failoverReason, long headersMillis) {
    }

    /** The provider refused the request itself (4xx other than 401/403/429): relayed to the client. */
    public static class ClientError extends RuntimeException {
        private final int status;
        private final byte[] body;
        private final Candidate candidate;
        private final int attempts;

        ClientError(int status, byte[] body, Candidate candidate, int attempts) {
            super("upstream " + status);
            this.status = status;
            this.body = body;
            this.candidate = candidate;
            this.attempts = attempts;
        }

        public int status() {
            return status;
        }

        public byte[] body() {
            return body;
        }

        public Candidate candidate() {
            return candidate;
        }

        public int attempts() {
            return attempts;
        }
    }

    private final KeySelector keys;
    private final RouteHealth health;
    private final UpstreamClient upstream;
    private final LlmSecretBox box;
    private final LlmConfigRepository config;
    private final UpstreamUrlGuard guard;
    private final AppSettings settings;
    private final JsonMapper json;
    private final fr.alex_app.api.llm.metering.LlmAlerts alerts;
    private final Clock clock;

    public FailoverExecutor(KeySelector keys, RouteHealth health, UpstreamClient upstream, LlmSecretBox box,
            LlmConfigRepository config, UpstreamUrlGuard guard, AppSettings settings, JsonMapper json,
            fr.alex_app.api.llm.metering.LlmAlerts alerts, Clock clock) {
        this.keys = keys;
        this.health = health;
        this.upstream = upstream;
        this.box = box;
        this.config = config;
        this.guard = guard;
        this.settings = settings;
        this.json = json;
        this.alerts = alerts;
        this.clock = clock;
    }

    public Success execute(List<Candidate> candidates, ClientRequest request, UUID userId) {
        Instant start = clock.instant();
        Instant deadline = start.plus(settings.duration(LlmSettings.MAX_DURATION));
        int maxKeys = (int) settings.number(LlmSettings.FAILOVER_MAX_KEY_ATTEMPTS);
        int attempts = 0;
        String reason = null;
        boolean lastWasTimeout = false;
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            RequestSanitizer.Upstream sent = RequestSanitizer.forRoute(request, c.model(), c.provider().dialect(), userId,
                    i == 0);
            byte[] body = json.writeValueAsBytes(sent.body());
            boolean routeFailed = false;
            List<ProviderKey> order = keys.order(c.provider(), userId);
            for (int k = 0; k < Math.min(maxKeys, order.size()) && !routeFailed; k++) {
                if (clock.instant().isAfter(deadline)) {
                    throw timeout(attempts);
                }
                ProviderKey key = order.get(k);
                attempts++;
                keys.count(key.id());
                Instant before = clock.instant();
                try {
                    guard.check(c.provider().baseUrl());
                    Opened r = upstream.open(c.provider(), box.open(config.keySecret(key.id()), key.id()), body,
                            request.stream());
                    long headers = clock.millis() - before.toEpochMilli();
                    int s = r.status();
                    if (s / 100 == 2) {
                        health.success(RouteHealth.route(c.model().id()));
                        health.success(RouteHealth.key(key.id()));
                        config.recordKeyUse(key.id(), clock.instant());
                        return new Success(c, key, sent, r, attempts, reason, headers);
                    }
                    if (s == 401 || s == 403) {
                        discard(r);
                        health.rejected(RouteHealth.key(key.id()), "HTTP_" + s);
                        alerts.keyRejected(c.provider().code() + " / " + key.label());
                        config.recordKeyFailure(key.id(), "HTTP_" + s, clock.instant());
                        reason = "AUTH";
                        continue;
                    }
                    if (s == 429) {
                        discard(r);
                        health.failure(RouteHealth.key(key.id()), "HTTP_429");
                        config.recordKeyFailure(key.id(), "HTTP_429", clock.instant());
                        reason = "HTTP_429";
                        continue;
                    }
                    if (s >= 500) {
                        discard(r);
                        routeFailed(c, "HTTP_" + s);
                        reason = "HTTP_5XX";
                        routeFailed = true;
                        continue;
                    }
                    byte[] refused = read(r);
                    log.warn("llm: {} / {} refused the request: HTTP {} {}", c.provider().code(),
                            c.model().routeId(), s, refusal(json, refused));
                    throw new ClientError(s, refused, c, attempts);
                } catch (UpstreamUnreachable e) {
                    lastWasTimeout = e.failure() == UpstreamClient.Failure.TIMEOUT;
                    if (lastWasTimeout && !request.stream()) {
                        routeFailed(c, "TIMEOUT");
                        throw timeout(attempts);
                    }
                    routeFailed(c, e.failure().name());
                    reason = lastWasTimeout ? "TIMEOUT" : "CONNECT";
                    routeFailed = true;
                }
            }
            if (!routeFailed && !order.isEmpty()) {
                routeFailed(c, "KEYS");
            }
        }
        if (lastWasTimeout) {
            throw timeout(attempts);
        }
        throw new OpenAiException(HttpStatus.BAD_GATEWAY, "upstream_error", "server_error",
                "The model provider failed (" + attempts + " attempt" + (attempts > 1 ? "s" : "") + ").", false, null);
    }

    private void routeFailed(Candidate c, String error) {
        if (health.failure(RouteHealth.route(c.model().id()), error)) {
            alerts.routeDown(c.model().routeId());
        }
    }

    private static OpenAiException timeout(int attempts) {
        return new OpenAiException(HttpStatus.GATEWAY_TIMEOUT, "upstream_timeout", "server_error",
                "The model provider did not answer in time (" + attempts + " attempt" + (attempts > 1 ? "s" : "")
                        + "). Use stream: true for long reasoning.", false, null);
    }

    private static void discard(Opened r) {
        try (var in = r.body()) {
            in.readNBytes(64 * 1024);
        } catch (IOException ignored) {
            // nothing to relay
        }
    }

    /**
     * What a provider's 4xx says, for the log, without what the client wrote: the OpenAI `error` (code, message) or
     * Mistral's flat `message` (and `param`), the FastAPI `detail` (type, loc, msg per field), never `input`, which
     * may echo the messages. (tested)
     */
    static String refusal(JsonMapper json, byte[] body) {
        try {
            JsonNode root = json.readTree(body);
            if (root.path("detail").isArray()) {
                List<String> out = new ArrayList<>();
                for (JsonNode d : root.path("detail")) {
                    out.add(d.path("type").asString("") + " " + d.path("loc") + " " + d.path("msg").asString(""));
                }
                return cut(String.join("; ", out));
            }
            JsonNode e = root.path("error");
            if (e.isObject()) {
                return cut(e.path("code").asString("") + " " + e.path("message").asString(""));
            }
            if (root.path("message").isString()) {
                return cut(root.path("code").asString("") + " " + root.path("message").asString("")
                        + (root.path("param").isString() ? " (param " + root.path("param").asString() + ")" : ""));
            }
            JsonNode detail = root.path("detail");
            return detail.isString() ? cut(detail.asString()) : "(unrecognised body)";
        } catch (RuntimeException e) {
            return "(not JSON)";
        }
    }

    private static String cut(String s) {
        return s.length() > 500 ? s.substring(0, 500) + "…" : s;
    }

    private static byte[] read(Opened r) {
        try (var in = r.body()) {
            return in.readNBytes(256 * 1024);
        } catch (IOException e) {
            return new byte[0];
        }
    }
}
