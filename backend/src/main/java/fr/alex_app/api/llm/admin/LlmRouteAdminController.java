package fr.alex_app.api.llm.admin;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;
import fr.alex_app.api.llm.config.LlmConfig.Model;
import fr.alex_app.api.llm.config.LlmConfig.Provider;
import fr.alex_app.api.llm.config.LlmConfig.ProviderKey;
import fr.alex_app.api.llm.config.LlmConfigRepository;
import fr.alex_app.api.llm.metering.Usage;
import fr.alex_app.api.llm.policy.Policy;
import fr.alex_app.api.llm.policy.PolicyResolver;
import fr.alex_app.api.llm.pricing.Pricing;
import fr.alex_app.api.llm.proxy.RequestSanitizer;
import fr.alex_app.api.llm.routing.FailoverExecutor;
import fr.alex_app.api.llm.routing.RouteHealth;
import fr.alex_app.api.llm.routing.RoutePlanner;
import fr.alex_app.api.llm.routing.RoutePlanner.Candidate;
import fr.alex_app.api.security.AuthUser;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Route tests, routing simulation and health (CONCEPTION-model-router.md §5.4 "Tests", "Supervision"). A test is a
 * real call of one route without failover; its reply is returned (truncated) and never stored.
 */
@RestController
@RequestMapping("/admin/llm")
class LlmRouteAdminController {

    record TestRequest(String prompt, Boolean stream, String reasoningEffort) {
    }

    record TestResult(String routeId, boolean ok, int httpStatus, long latencyFirstByteMs, long durationMs, Usage usage,
            Long costMicroEur, Long billedMicroEur, String reply, String error) {
    }

    record SimulateRequest(UUID userId, String plan, String model, Long inputTokens) {
    }

    record Simulation(String requested, List<Map<String, Object>> candidates, List<RoutePlanner.Excluded> excluded,
            String error) {
    }

    record HealthLine(String kind, String id, String label, int consecutiveFailures, java.time.Instant quarantinedUntil,
            String lastError, java.time.Instant lastErrorAt, java.time.Instant lastSuccessAt) {
    }

    private final LlmConfigRepository config;
    private final FailoverExecutor executor;
    private final RoutePlanner planner;
    private final PolicyResolver policies;
    private final RouteHealth health;
    private final JsonMapper json;
    private final Clock clock;

    LlmRouteAdminController(LlmConfigRepository config, FailoverExecutor executor, RoutePlanner planner,
            PolicyResolver policies, RouteHealth health, JsonMapper json, Clock clock) {
        this.config = config;
        this.executor = executor;
        this.planner = planner;
        this.policies = policies;
        this.health = health;
        this.json = json;
        this.clock = clock;
    }

    @PostMapping("/models/{modelId}/test")
    TestResult test(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID modelId,
            @RequestBody(required = false) TestRequest body) {
        Model m = config.model(modelId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such route."));
        return run(admin.id(), m, body == null ? new TestRequest(null, null, null) : body);
    }

    @PostMapping("/models/test-all")
    List<TestResult> testAll(@AuthenticationPrincipal AuthUser admin) {
        return config.models().stream().filter(Model::enabled)
                .map(m -> run(admin.id(), m, new TestRequest(null, false, null))).toList();
    }

    @PostMapping("/routing/simulate")
    Simulation simulate(@RequestBody SimulateRequest r) {
        Policy policy;
        if (r.userId() != null) {
            policy = policies.resolve(r.userId()).orElse(null);
            if (policy == null) {
                return new Simulation(r.model(), List.of(), List.of(), "llm_access_required");
            }
        } else {
            policy = config.planByCode(r.plan() == null ? "offert" : r.plan()).map(policies::forPlan)
                    .orElseThrow(() -> ApiException.validation("plan", "UNKNOWN", "No such AI plan."));
        }
        try {
            RoutePlanner.Plan p = planner.plan(policy, r.model(), null, r.inputTokens() == null ? 0 : r.inputTokens(), true);
            List<Map<String, Object>> out = new ArrayList<>();
            for (Candidate c : p.candidates()) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("routeId", c.model().routeId());
                line.put("priority", c.model().priority());
                line.put("region", c.provider().region().name());
                line.put("provider", c.provider().code());
                out.add(line);
            }
            return new Simulation(p.requested(), out, p.excluded(), null);
        } catch (OpenAiException e) {
            return new Simulation(r.model(), List.of(), List.of(), e.code());
        }
    }

    @GetMapping("/health")
    List<HealthLine> health() {
        List<HealthLine> out = new ArrayList<>();
        for (Model m : config.models()) {
            RouteHealth.State s = health.state(RouteHealth.route(m.id()));
            out.add(new HealthLine("ROUTE", m.id().toString(), m.routeId(), s.consecutiveFailures(),
                    s.quarantinedAt(clock.instant()) ? s.quarantinedUntil() : null, s.lastError(), s.lastErrorAt(),
                    s.lastSuccessAt()));
        }
        for (Provider p : config.providers()) {
            for (ProviderKey k : config.keys(p.id())) {
                RouteHealth.State s = health.state(RouteHealth.key(k.id()));
                out.add(new HealthLine("KEY", k.id().toString(), p.code() + " / " + k.label(), s.consecutiveFailures(),
                        s.quarantinedAt(clock.instant()) ? s.quarantinedUntil() : null, s.lastError(), s.lastErrorAt(),
                        s.lastSuccessAt()));
            }
        }
        return out;
    }

    @PostMapping("/models/{modelId}/health/reset")
    ResponseEntity<Void> resetRoute(@PathVariable UUID modelId) {
        health.reset(RouteHealth.route(modelId));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/providers/{providerId}/keys/{keyId}/health/reset")
    ResponseEntity<Void> resetKey(@PathVariable UUID providerId, @PathVariable UUID keyId) {
        health.reset(RouteHealth.key(keyId));
        return ResponseEntity.noContent().build();
    }

    private TestResult run(UUID adminId, Model m, TestRequest t) {
        Provider p = config.provider(m.providerId()).orElseThrow();
        boolean stream = Boolean.TRUE.equals(t.stream());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("messages", List.of(Map.of("role", "user", "content",
                t.prompt() == null || t.prompt().isBlank() ? "Réponds uniquement : OK" : t.prompt())));
        body.put("max_tokens", 16);
        body.put("stream", stream);
        if (t.reasoningEffort() != null) {
            body.put("reasoning_effort", t.reasoningEffort());
        }
        long start = clock.millis();
        try {
            var request = RequestSanitizer.read(body);
            FailoverExecutor.Success ok = executor.execute(List.of(new Candidate(m, p)), request, adminId);
            StringBuilder reply = new StringBuilder();
            Usage usage = stream ? readStream(ok, reply) : readJson(ok, reply);
            long duration = clock.millis() - start;
            Long cost = null;
            Long billed = null;
            Long fx = config.fxRate(p.priceCurrency(), clock.instant()).orElse(null);
            if (usage != null && fx != null) {
                Pricing.Amount a = Pricing.price(new Pricing.Rates(m.costInput(), m.costCachedInput(), m.costOutput(), fx,
                        m.marginBp(), m.minChargeMicroEur()), new Pricing.Tokens(usage.prompt(), usage.cached(),
                                usage.completion()), 10_000);
                cost = a.costMicroEur();
                billed = a.billedMicroEur();
            }
            String text = reply.length() > 500 ? reply.substring(0, 500) : reply.toString();
            return new TestResult(m.routeId(), true, ok.response().status(), ok.headersMillis(), duration, usage, cost,
                    billed, text, usage == null ? "NO_USAGE" : null);
        } catch (FailoverExecutor.ClientError e) {
            return new TestResult(m.routeId(), false, e.status(), 0, clock.millis() - start, null, null, null, null,
                    "HTTP_" + e.status());
        } catch (OpenAiException e) {
            return new TestResult(m.routeId(), false, e.status().value(), 0, clock.millis() - start, null, null, null,
                    null, e.code());
        }
    }

    private Usage readJson(FailoverExecutor.Success ok, StringBuilder reply) {
        try (var in = ok.response().body()) {
            JsonNode answer = json.readTree(in.readAllBytes());
            reply.append(answer.path("choices").path(0).path("message").path("content").asString(""));
            return Usage.of(answer.get("usage"));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private Usage readStream(FailoverExecutor.Success ok, StringBuilder reply) {
        Usage usage = null;
        try (var r = new BufferedReader(new InputStreamReader(ok.response().body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.startsWith("data:") || line.contains("[DONE]")) {
                    continue;
                }
                JsonNode chunk = json.readTree(line.substring(5).strip());
                for (JsonNode c : chunk.path("choices")) {
                    reply.append(c.path("delta").path("content").asString(""));
                }
                Usage u = Usage.of(chunk.get("usage"));
                if (u != null) {
                    usage = u;
                }
            }
        } catch (IOException | RuntimeException e) {
            // what was read stays
        }
        return usage;
    }
}
