package fr.alex_app.api.llm.proxy;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.llm.LlmProperties;
import fr.alex_app.api.llm.OpenAiErrors;
import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;
import fr.alex_app.api.llm.auth.LlmCaller;
import fr.alex_app.api.llm.policy.Policy;
import fr.alex_app.api.llm.policy.PolicyResolver;
import fr.alex_app.api.llm.routing.RoutePlanner;
import fr.alex_app.api.llm.routing.RoutePlanner.Candidate;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The OpenAI-compatible API (CONCEPTION-model-router.md §4): `/models` (the routes this account may use, its
 * prices, the default first) and `/chat/completions`. Never shows a purchase price, a margin, a provider key or an
 * internal identifier at the provider.
 */
@RestController
@RequestMapping("/llm/v1")
class LlmApiController {

    private final ChatService chat;
    private final PolicyResolver policies;
    private final RoutePlanner planner;
    private final ModelDescriber models;
    private final LlmProperties properties;
    private final fr.alex_app.api.llm.metering.LlmUsageService usage;
    private final Clock clock;

    LlmApiController(ChatService chat, PolicyResolver policies, RoutePlanner planner, ModelDescriber models,
            LlmProperties properties, fr.alex_app.api.llm.metering.LlmUsageService usage, Clock clock) {
        this.chat = chat;
        this.policies = policies;
        this.planner = planner;
        this.models = models;
        this.properties = properties;
        this.usage = usage;
        this.clock = clock;
    }

    @GetMapping("/models")
    Map<String, Object> models(HttpServletRequest request) {
        LlmCaller caller = LlmCaller.of(request);
        Policy policy = policy(caller);
        List<Candidate> visible = planner.visible(planner.catalog(), policy, caller.keyAllowedRoutes());
        List<Map<String, Object>> data = new java.util.ArrayList<>();
        for (int i = 0; i < visible.size(); i++) {
            data.add(models.describe(visible.get(i), i == 0, policy));
        }
        return Map.of("object", "list", "data", data);
    }

    @GetMapping("/models/{routeId}")
    Map<String, Object> model(HttpServletRequest request, @PathVariable String routeId) {
        LlmCaller caller = LlmCaller.of(request);
        Policy policy = policy(caller);
        List<Candidate> visible = planner.visible(planner.catalog(), policy, caller.keyAllowedRoutes());
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i).model().routeId().equals(routeId)) {
                return models.describe(visible.get(i), i == 0, policy);
            }
        }
        throw new OpenAiException(HttpStatus.NOT_FOUND, "model_not_found", "invalid_request_error",
                "The model `" + routeId + "` does not exist or is not available.", false, null);
    }

    /** The account's consumption of the period (CONCEPTION-model-router.md §4.4). */
    @GetMapping("/usage")
    Map<String, Object> usage(HttpServletRequest request) {
        LlmCaller caller = LlmCaller.of(request);
        return usage.current(caller.userId(), policy(caller), caller.keyId(), caller.keyMonthlyBudgetMicroEur(),
                caller.keyName(), caller.keyPrefix());
    }

    /**
     * Written straight to the response (on a virtual thread a 10-minute stream blocks nothing): errors raised before
     * the first byte still reach LlmExceptionHandler; after it, SseRelay ends the stream with an error event.
     */
    @PostMapping(value = "/chat/completions")
    void completions(HttpServletRequest request, HttpServletResponse response, @RequestBody byte[] body,
            @RequestHeader(value = "x-alex-failover", required = false) String failover) throws java.io.IOException {
        LlmCaller caller = LlmCaller.of(request);
        Policy policy = policy(caller);
        if (body.length > policy.maxRequestBytes()) {
            throw new OpenAiException(HttpStatus.PAYLOAD_TOO_LARGE, "request_too_large", "invalid_request_error",
                    "The request is larger than your plan allows (" + policy.maxRequestBytes() + " bytes).", false, null);
        }
        ChatService.Answer a = chat.complete(caller, policy, body, !"off".equalsIgnoreCase(failover));
        a.headers().forEach(response::setHeader);
        response.setHeader("x-should-retry", "false");
        response.setStatus(a.status());
        if (a.stream() != null) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
            response.setHeader("X-Accel-Buffering", "no");
            response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE + ";charset=UTF-8");
            response.flushBuffer();
            a.stream().writeTo(response.getOutputStream());
            return;
        }
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getOutputStream().write(a.body());
    }

    private Policy policy(LlmCaller caller) {
        if (!properties.enabled()) {
            throw new OpenAiException(HttpStatus.SERVICE_UNAVAILABLE, "router_disabled", "server_error",
                    "The AI assistant is not open yet.", false, null);
        }
        Policy p = policies.resolve(caller.userId()).orElseThrow(OpenAiErrors::accessRequired);
        if (p.suspended()) {
            throw new OpenAiException(HttpStatus.FORBIDDEN, "account_suspended", "invalid_request_error",
                    "This account's AI access is suspended.", false, null);
        }
        return p;
    }
}
