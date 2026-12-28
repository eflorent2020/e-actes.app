package fr.alex_app.api.llm.access;

import java.util.List;

import org.springframework.stereotype.Component;

import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.fulfillment.Fulfillment;
import fr.alex_app.api.llm.config.LlmConfigRepository;

/**
 * "LLM_ALLOWANCE": the product gives an AI plan (credits included per period, CONCEPTION-model-router.md §20.2).
 * Checks that `config.llm_plan` (and `config.trial_llm_plan` when present) name existing plans; the periods
 * themselves arrive with the metering.
 */
@Component
class LlmAllowanceFulfillment implements Fulfillment {

    private final LlmConfigRepository config;

    LlmAllowanceFulfillment(LlmConfigRepository config) {
        this.config = config;
    }

    @Override
    public String code() {
        return "LLM_ALLOWANCE";
    }

    @Override
    public List<String> validateConfig(BillingProduct product) {
        String plan = product.configString("llm_plan");
        if (plan == null) {
            return List.of("config.llm_plan: the AI plan of the product");
        }
        if (config.planByCode(plan).isEmpty()) {
            return List.of("config.llm_plan: no AI plan " + plan);
        }
        String trial = product.configString("trial_llm_plan");
        if (trial != null && config.planByCode(trial).isEmpty()) {
            return List.of("config.trial_llm_plan: no AI plan " + trial);
        }
        return List.of();
    }
}
