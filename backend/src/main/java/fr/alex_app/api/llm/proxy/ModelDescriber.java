package fr.alex_app.api.llm.proxy;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import fr.alex_app.api.llm.config.LlmConfigRepository;
import fr.alex_app.api.llm.policy.Policy;
import fr.alex_app.api.llm.pricing.Pricing;
import fr.alex_app.api.llm.routing.RoutePlanner.Candidate;

/**
 * A route as the clients see it (GET /llm/v1/models, GET /account/llm/config): OpenAI fields, then `alex_*`
 * (provider, region, reasoning, the client's price). Never the purchase price, the margin or the exchange rate.
 */
@Component
class ModelDescriber {

    private final LlmConfigRepository config;
    private final Clock clock;

    ModelDescriber(LlmConfigRepository config, Clock clock) {
        this.config = config;
        this.clock = clock;
    }

    /** One route as /models shows it: OpenAI fields, then `alex_*` (provider, region, reasoning, the client's price). */
    Map<String, Object> describe(Candidate c, boolean isDefault, Policy policy) {
        var m = c.model();
        var p = c.provider();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", m.routeId());
        out.put("object", "model");
        out.put("created", m.createdAt().getEpochSecond());
        out.put("owned_by", p.code());
        out.put("alex_default", isDefault);
        out.put("alex_priority", m.priority());
        out.put("alex_display_name", m.displayName());
        out.put("alex_description", m.description());
        out.put("alex_upstream_model", m.upstreamModel());
        out.put("alex_provider", p.displayName());
        out.put("alex_region", p.region().inEu() ? "EU" : p.region().name());
        out.put("alex_region_label", p.region().inEu() ? "Europe" : p.region() == fr.alex_app.api.llm.config.LlmConfig.Region.US ? "États-Unis" : "Hors UE");
        Map<String, Object> reasoning = new LinkedHashMap<>();
        reasoning.put("recommended", m.recommendedReasoningEffort());
        reasoning.put("allowed", m.allowedReasoningEfforts());
        out.put("alex_reasoning", reasoning);
        out.put("alex_context_window", m.contextWindow());
        out.put("alex_max_output_tokens", m.maxOutputTokens());
        Long fx = config.fxRate(p.priceCurrency(), clock.instant()).orElse(null);
        if (fx != null) {
            Map<String, BigDecimal> price = new LinkedHashMap<>();
            price.put("input", Pricing.customerEurPerMtok(m.costInput(), fx, m.marginBp(), policy.priceFactorBp()));
            price.put("cached_input", Pricing.customerEurPerMtok(m.costCachedInput(), fx, m.marginBp(), policy.priceFactorBp()));
            price.put("output", Pricing.customerEurPerMtok(m.costOutput(), fx, m.marginBp(), policy.priceFactorBp()));
            out.put("alex_price_eur_per_mtok", price);
        }
        return out;
    }
}
