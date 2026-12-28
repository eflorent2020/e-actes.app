package fr.alex_app.api.llm.metering;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import fr.alex_app.api.llm.auth.LlmCaller;
import fr.alex_app.api.llm.config.LlmConfig.ProviderKey;
import fr.alex_app.api.llm.policy.Policy;
import fr.alex_app.api.llm.routing.RoutePlanner.Candidate;

/**
 * Where a request is reserved before the call and settled after (CONCEPTION-model-router.md §8.3). The router calls
 * it around every request; the reservation and the request log arrive with the metering phase (no-op until then,
 * which is why /llm/v1 stays closed in production: alex.llm.enabled).
 */
@Component
public class UsageMeter {

    public record Start(UUID requestId, LlmCaller caller, Policy policy, List<Candidate> candidates,
            long estimatedInputTokens, long maxOutputTokens, boolean stream) {
    }

    public enum Status {
        DONE, FAILED, ESTIMATED
    }

    public record End(UUID requestId, Candidate served, ProviderKey key, Usage usage, Status status, int attempts,
            String requestedRoute, String failoverReason, String reasoningEffort, int upstreamStatus,
            long firstByteMillis, long durationMillis, String errorCode) {
    }

    /** Throws an OpenAI error (insufficient_quota, rate_limit_exceeded…) when the request may not start. */
    public void begin(Start start) {
    }

    public void end(End end) {
    }
}
