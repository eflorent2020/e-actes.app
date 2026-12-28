package fr.alex_app.api.llm.policy;

import fr.alex_app.api.llm.config.LlmConfig.Plan;

/**
 * What an account may do with the router right now (CONCEPTION-model-router.md §9.1, §9.2, §9.5): its AI plan, then
 * the account's own limits over it (`eu_only` can only be hardened).
 */
public record Policy(Plan plan, long monthlyBudgetMicroEur, int requestsPerMinute, int concurrentStreams,
        int maxRequestBytes, boolean euOnly, boolean suspended, int priceFactorBp) {

    public String planCode() {
        return plan.code();
    }
}
