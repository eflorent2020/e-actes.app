package fr.alex_app.api.llm.access;

import java.time.Clock;
import java.util.List;

import org.springframework.stereotype.Component;

import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.fulfillment.Fulfillment;
import fr.alex_app.api.llm.config.LlmConfig.Plan;
import fr.alex_app.api.llm.config.LlmConfigRepository;
import fr.alex_app.api.llm.credits.PeriodService;

/**
 * "LLM_ALLOWANCE": the product gives an AI plan, its included credits per period (CONCEPTION-model-router.md
 * §20.2). The subscription's dates make the periods, the plan's budget frozen at opening: the trial is one period
 * with `config.trial_llm_plan` (a reduced budget), each paid period then one; an upgrade opens a period now, a
 * downgrade (to a product without the AI) or the end closes it. No carry-over.
 */
@Component
class LlmAllowanceFulfillment implements Fulfillment {

    private final LlmConfigRepository config;
    private final PeriodService periods;
    private final Clock clock;

    LlmAllowanceFulfillment(LlmConfigRepository config, PeriodService periods, Clock clock) {
        this.config = config;
        this.periods = periods;
        this.clock = clock;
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

    @Override
    public void onTrialStarted(Subscription s) {
        String code = s.product().configString("trial_llm_plan");
        open(s, s.product(), code != null ? code : s.product().configString("llm_plan"));
    }

    @Override
    public void onSubscriptionStarted(Subscription s) {
        open(s, s.product(), s.product().configString("llm_plan"));
    }

    @Override
    public void onSubscriptionRenewed(Subscription s) {
        open(s, s.product(), s.product().configString("llm_plan"));
    }

    @Override
    public void onSubscriptionChanged(Subscription s, BillingProduct from, BillingProduct to) {
        boolean had = from.fulfillments().contains(code());
        boolean has = to.fulfillments().contains(code());
        if (has && !had) {
            // an upgrade: a period from now to the end of the paid one (the trial's when in trial)
            Subscription now = new Subscription(s.id(), s.userId(), to, s.priceId(), clock.instant(),
                    s.trialEnd() != null && s.periodEnd() == null ? s.trialEnd() : s.periodEnd(), s.trialEnd());
            String trialPlan = to.configString("trial_llm_plan");
            boolean trialing = s.trialEnd() != null && s.trialEnd().isAfter(clock.instant());
            open(now, to, trialing && trialPlan != null ? trialPlan : to.configString("llm_plan"));
        } else if (had && !has) {
            periods.closeSubscription(s.userId(), clock.instant());
        }
    }

    @Override
    public void onSubscriptionEnded(Subscription s) {
        periods.closeSubscription(s.userId(), clock.instant());
    }

    private void open(Subscription s, BillingProduct product, String planCode) {
        Plan plan = config.planByCode(planCode)
                .orElseThrow(() -> new IllegalStateException("product " + product.code() + ": no AI plan " + planCode));
        java.time.Instant start = s.periodStart() != null ? s.periodStart() : clock.instant();
        java.time.Instant end = s.periodEnd() != null ? s.periodEnd() : s.trialEnd();
        if (end == null || !end.isAfter(start)) {
            return;
        }
        periods.openSubscription(s.userId(), start, end, plan.id(), plan.monthlyBudgetMicroEur(), clock.instant());
    }
}
