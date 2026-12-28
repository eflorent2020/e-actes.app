package fr.alex_app.api.llm.proxy;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.springframework.stereotype.Service;

import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.llm.LlmSettings;
import fr.alex_app.api.llm.auth.LlmCaller;
import fr.alex_app.api.llm.config.LlmConfigRepository;
import fr.alex_app.api.llm.metering.Usage;
import fr.alex_app.api.llm.metering.UsageMeter;
import fr.alex_app.api.llm.policy.Policy;
import fr.alex_app.api.llm.routing.FailoverExecutor;
import fr.alex_app.api.llm.routing.RoutePlanner;
import fr.alex_app.api.llm.routing.RoutePlanner.Candidate;
import tools.jackson.databind.json.JsonMapper;

/**
 * One Chat Completions request through the router (CONCEPTION-model-router.md §4.3, §5.5, §8.3): plan the routes,
 * let the meter reserve, try them, relay the answer, let the meter settle. Shared by the API and the admin test.
 */
@Service
public class ChatService {

    /** What the controller sends back: response headers and either a body or a stream. */
    public record Answer(Map<String, String> headers, int status, String contentType, byte[] body, SseRelay stream) {
    }

    private final RoutePlanner planner;
    private final FailoverExecutor executor;
    private final UsageMeter meter;
    private final LlmConfigRepository config;
    private final AppSettings settings;
    private final JsonMapper json;
    private final Clock clock;
    /** Providers seen ending a stream without usage, in a row (supports_stream_usage measured, §7.2). */
    private final Map<UUID, AtomicInteger> missingUsage = new ConcurrentHashMap<>();

    private final LlmShutdown shutdown;

    public ChatService(RoutePlanner planner, FailoverExecutor executor, UsageMeter meter, LlmConfigRepository config,
            AppSettings settings, JsonMapper json, LlmShutdown shutdown, Clock clock) {
        this.shutdown = shutdown;
        this.planner = planner;
        this.executor = executor;
        this.meter = meter;
        this.config = config;
        this.settings = settings;
        this.json = json;
        this.clock = clock;
    }

    public Answer complete(LlmCaller caller, Policy policy, byte[] raw, boolean failover) {
        if (shutdown.draining()) {
            throw new fr.alex_app.api.llm.OpenAiErrors.OpenAiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "server_restarting", "server_error", "The server is restarting: send the request again.", true, 5L);
        }
        Map<String, Object> body = parse(raw);
        RequestSanitizer.ClientRequest request = RequestSanitizer.read(body);
        long estimated = RequestSanitizer.estimateInputTokens(raw);
        RoutePlanner.Plan plan = planner.plan(policy, request.model(), caller.keyAllowedRoutes(), estimated, failover);
        UUID requestId = UUID.randomUUID();
        long maxOut = plan.candidates().stream().mapToLong(c -> request.maxTokens() == null ? c.model().maxOutputTokens()
                : Math.min(request.maxTokens(), c.model().maxOutputTokens())).max().orElse(0);
        meter.begin(new UsageMeter.Start(requestId, caller, policy, plan.candidates(), estimated, maxOut,
                request.stream()));
        Instant start = clock.instant();
        FailoverExecutor.Success ok;
        try {
            ok = executor.execute(plan.candidates(), request, caller.userId());
        } catch (FailoverExecutor.ClientError e) {
            end(requestId, e.candidate(), null, null, UsageMeter.Status.FAILED, e.attempts(), plan.requested(), null,
                    null, e.status(), 0, start, "upstream_" + e.status());
            return new Answer(headers(requestId, e.candidate(), plan.requested(), e.attempts(), null), e.status(),
                    "application/json", e.body(), null);
        } catch (RuntimeException e) {
            end(requestId, null, null, null, UsageMeter.Status.FAILED, 0, plan.requested(), null, null, 0, 0, start,
                    e instanceof fr.alex_app.api.llm.OpenAiErrors.OpenAiException o ? o.code() : "error");
            throw e;
        }
        Map<String, String> headers = headers(requestId, ok.candidate(), plan.requested(), ok.attempts(),
                ok.sent().reasoningEffort());
        if (!request.stream()) {
            byte[] answer = readAll(ok.response().body());
            Usage usage = usage(answer);
            end(requestId, ok.candidate(), ok, usage == null ? estimate(estimated, 0) : usage,
                    usage == null ? UsageMeter.Status.ESTIMATED : UsageMeter.Status.DONE, ok.attempts(), plan.requested(),
                    ok.failoverReason(), ok.sent().reasoningEffort(), ok.response().status(), ok.headersMillis(), start,
                    null);
            return new Answer(headers, ok.response().status(), "application/json", answer, null);
        }
        Candidate served = ok.candidate();
        Consumer<SseRelay.Result> onEnd = r -> {
            trackStreamUsage(served, r.usage() != null || r.end() != SseRelay.End.COMPLETED);
            boolean exact = r.usage() != null && r.end() == SseRelay.End.COMPLETED;
            Usage u = r.usage() != null ? r.usage() : estimate(estimated, r.contentChars());
            end(requestId, served, ok, u, exact ? UsageMeter.Status.DONE : UsageMeter.Status.ESTIMATED, ok.attempts(),
                    plan.requested(), ok.failoverReason(), ok.sent().reasoningEffort(), ok.response().status(),
                    ok.headersMillis() + r.firstByteMillis(), start, r.end() == SseRelay.End.COMPLETED ? null
                            : r.end().name().toLowerCase());
        };
        SseRelay relay = new SseRelay(ok.response().body(), request.wantsUsage(),
                settings.duration(LlmSettings.SSE_KEEPALIVE), Duration.ofSeconds(served.provider().timeoutFirstByteSeconds()),
                Duration.ofSeconds(served.provider().timeoutIdleSeconds()),
                start.plus(settings.duration(LlmSettings.MAX_DURATION)), json, clock, onEnd, shutdown::aborting);
        return new Answer(headers, 200, "text/event-stream", null, relay);
    }

    private void end(UUID requestId, Candidate served, FailoverExecutor.Success ok, Usage usage,
            UsageMeter.Status status, int attempts, String requested, String reason, String effort, int upstreamStatus,
            long firstByte, Instant start, String error) {
        meter.end(new UsageMeter.End(requestId, served, ok == null ? null : ok.key(), usage == null ? Usage.NONE : usage,
                status, attempts, requested, reason, effort, upstreamStatus, firstByte,
                Duration.between(start, clock.instant()).toMillis(), error));
    }

    /** A provider that never sends usage in streams is marked (estimates from then on) after 3 in a row. */
    private void trackStreamUsage(Candidate served, boolean hadUsage) {
        AtomicInteger n = missingUsage.computeIfAbsent(served.provider().id(), x -> new AtomicInteger());
        if (hadUsage) {
            n.set(0);
            if (!served.provider().supportsStreamUsage()) {
                config.setStreamUsageSupport(served.provider().id(), true);
            }
        } else if (n.incrementAndGet() >= 3 && served.provider().supportsStreamUsage()) {
            config.setStreamUsageSupport(served.provider().id(), false);
        }
    }

    private static Map<String, String> headers(UUID requestId, Candidate served, String requested, int attempts,
            String effort) {
        Map<String, String> h = new java.util.LinkedHashMap<>();
        h.put("x-request-id", requestId.toString());
        if (served != null) {
            h.put("x-alex-route", served.model().routeId());
            if (!served.model().routeId().equals(requested) && attempts > 1) {
                h.put("x-alex-failover-from", requested);
            }
        }
        h.put("x-alex-attempts", Integer.toString(Math.max(attempts, 1)));
        if (effort != null) {
            h.put("x-alex-reasoning-effort", effort);
        }
        return h;
    }

    /** Input estimated from the bytes; output from the characters relayed (about 4 per token). (pure) */
    static Usage estimate(long estimatedInput, long chars) {
        return new Usage(estimatedInput, 0, (chars + 3) / 4, 0);
    }

    private Usage usage(byte[] answer) {
        try {
            return Usage.of(json.readTree(answer).get("usage"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(byte[] raw) {
        try {
            Object value = json.readValue(raw, Object.class);
            if (value instanceof Map<?, ?> m) {
                return (Map<String, Object>) m;
            }
        } catch (RuntimeException e) {
            // answered below
        }
        throw fr.alex_app.api.llm.OpenAiErrors.invalidRequest("The body must be a JSON object.");
    }

    private static byte[] readAll(InputStream in) {
        try (in) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new fr.alex_app.api.llm.OpenAiErrors.OpenAiException(org.springframework.http.HttpStatus.BAD_GATEWAY,
                    "upstream_error", "server_error", "The model provider's answer broke.", false, null);
        }
    }
}
