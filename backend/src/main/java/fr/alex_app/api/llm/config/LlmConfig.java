package fr.alex_app.api.llm.config;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The router's configuration as stored (CONCEPTION-model-router.md §5, §9.1). Never carries a secret. */
public final class LlmConfig {

    private LlmConfig() {
    }

    public enum Region {
        FR, EU, US, OTHER;

        /** FR is part of the EU for the "EU only" rule. */
        public boolean inEu() {
            return this == FR || this == EU;
        }
    }

    public enum KeyStrategy {
        PRIORITY, ROUND_ROBIN, STICKY
    }

    public record Provider(UUID id, String code, String displayName, String legalEntity, String country,
            Region region, String dataRetention, String dialect, String baseUrl, KeyStrategy keyStrategy,
            boolean supportsStreamUsage, String priceCurrency, int timeoutHeadersSeconds, int timeoutFirstByteSeconds,
            int timeoutIdleSeconds, boolean enabled, Instant createdAt, Instant updatedAt) {
    }

    /** A provider key without its secret (`secretLast4` only). */
    public record ProviderKey(UUID id, UUID providerId, String label, int priority, String secretLast4,
            Integer rpmLimit, boolean enabled, Instant createdAt, Instant rotatedAt, Instant lastUsedAt,
            Instant lastFailureAt, String lastFailureCode) {
    }

    /** A route: one model at one provider, its purchase prices (micro-units of the provider's currency per Mtok). */
    public record Model(UUID id, String routeId, String displayName, String description, UUID providerId,
            String upstreamModel, String recommendedReasoningEffort, List<String> allowedReasoningEfforts,
            int maxOutputTokens, int contextWindow, Map<String, Object> extraParams, long costInput,
            long costCachedInput, long costOutput, int marginBp, long minChargeMicroEur, List<String> allowedPlans,
            int priority, boolean failoverTarget, boolean enabled, Instant createdAt, Instant updatedAt) {
    }

    /** An AI plan: limits only, its price is the one of the product that sells it (billing). */
    public record Plan(UUID id, String code, String displayName, long monthlyBudgetMicroEur, int priceFactorBp,
            int requestsPerMinute, int concurrentStreams, int maxRequestBytes, boolean euOnly,
            List<Integer> alertThresholds, Instant createdAt, Instant updatedAt) {
    }

    public record FxRate(String currency, Instant validFrom, long eurPerUnitMicro, UUID createdBy, Instant createdAt) {
    }
}
