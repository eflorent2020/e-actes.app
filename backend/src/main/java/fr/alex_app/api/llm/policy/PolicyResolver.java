package fr.alex_app.api.llm.policy;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import fr.alex_app.api.llm.config.LlmConfig.Plan;
import fr.alex_app.api.llm.config.LlmConfigRepository;

/**
 * The effective plan of an account: the AI plan of its live right carrying LLM_ROUTER (a subscription first, its
 * trial plan while in trial, else a grant by an admin), then its overrides (llm_user_limit). Empty when no right
 * gives a plan.
 */
@Component
public class PolicyResolver {

    private record Limit(Long budget, Integer rpm, Integer streams, Boolean euOnly, boolean suspended) {
    }

    private final JdbcClient jdbc;
    private final LlmConfigRepository config;
    private final Clock clock;

    public PolicyResolver(JdbcClient jdbc, LlmConfigRepository config, Clock clock) {
        this.jdbc = jdbc;
        this.config = config;
        this.clock = clock;
    }

    public Optional<Policy> resolve(UUID userId) {
        Optional<String> planCode = jdbc.sql("""
                SELECT COALESCE(CASE WHEN s.status = 'TRIALING' THEN p.config->>'trial_llm_plan' END, p.config->>'llm_plan')
                FROM entitlement e JOIN billing_product p ON p.id = e.product_id
                LEFT JOIN billing_subscription s ON s.id = e.subscription_id
                WHERE e.user_id = :user AND e.role = 'LLM_ROUTER' AND e.ended_at IS NULL AND e.valid_from <= :now
                  AND (e.valid_until IS NULL OR e.valid_until > :now) AND p.config->>'llm_plan' IS NOT NULL
                ORDER BY (e.source = 'SUBSCRIPTION') DESC, e.valid_from DESC LIMIT 1""")
                .param("user", userId).param("now", ts(clock.instant())).query(String.class).optional();
        return planCode.flatMap(config::planByCode).map(plan -> apply(plan, limit(userId)));
    }

    /** The plan alone (admin simulation for a plan, without an account). */
    public Policy forPlan(Plan plan) {
        return apply(plan, new Limit(null, null, null, null, false));
    }

    private Limit limit(UUID userId) {
        return jdbc.sql("""
                SELECT monthly_budget_micro_eur, requests_per_minute, concurrent_streams, eu_only, suspended
                FROM llm_user_limit WHERE user_id = :user""")
                .param("user", userId)
                .query((rs, n) -> new Limit((Long) rs.getObject(1), (Integer) rs.getObject(2),
                        (Integer) rs.getObject(3), (Boolean) rs.getObject(4), rs.getBoolean(5)))
                .optional().orElse(new Limit(null, null, null, null, false));
    }

    /** The account's overrides over its plan; EU-only can only be hardened. (pure, tested) */
    static Policy apply(Plan plan, Limit l) {
        return new Policy(plan, l.budget() != null ? l.budget() : plan.monthlyBudgetMicroEur(),
                l.rpm() != null ? l.rpm() : plan.requestsPerMinute(),
                l.streams() != null ? l.streams() : plan.concurrentStreams(), plan.maxRequestBytes(),
                plan.euOnly() || Boolean.TRUE.equals(l.euOnly()), l.suspended(), plan.priceFactorBp());
    }
}
