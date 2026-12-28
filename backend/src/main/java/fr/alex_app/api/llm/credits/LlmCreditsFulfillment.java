package fr.alex_app.api.llm.credits;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.fulfillment.Fulfillment;
import fr.alex_app.api.llm.policy.Policy;
import fr.alex_app.api.llm.policy.PolicyResolver;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * "LLM_CREDITS": a top-up (CONCEPTION-model-router.md §20.4). `config = {credits_micro_eur, validity_days,
 * allowed_llm_plans}`; the lot is made from the order's frozen copy of the product, not the product now. A refund
 * takes back what remains (more only when forced: the wallet goes negative), a dispute freezes the lot, a lost one
 * takes its remainder.
 */
@Component
class LlmCreditsFulfillment implements Fulfillment {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.of("Europe/Paris"));

    private final Wallet wallet;
    private final PolicyResolver policies;
    private final CreditMail mail;
    private final Clock clock;

    LlmCreditsFulfillment(Wallet wallet, PolicyResolver policies, CreditMail mail, Clock clock) {
        this.wallet = wallet;
        this.policies = policies;
        this.mail = mail;
        this.clock = clock;
    }

    @Override
    public String code() {
        return "LLM_CREDITS";
    }

    @Override
    public List<String> validateConfig(BillingProduct product) {
        List<String> out = new ArrayList<>();
        if (product.kind() != BillingProduct.Kind.ONE_OFF) {
            out.add("kind: a top-up is ONE_OFF");
        }
        if (!(product.config().get("credits_micro_eur") instanceof Number n) || n.longValue() <= 0) {
            out.add("config.credits_micro_eur: the credits brought, in micro-euros");
        }
        Object days = product.config().get("validity_days");
        if (days != null && (!(days instanceof Number d) || d.intValue() < 30 || d.intValue() > 1095)) {
            out.add("config.validity_days: between 30 and 1095");
        }
        Object plans = product.config().get("allowed_llm_plans");
        if (plans != null && !(plans instanceof List<?>)) {
            out.add("config.allowed_llm_plans: a list of AI plan codes");
        }
        return out;
    }

    /** A top-up only for an account with an AI plan allowed by the product. */
    @Override
    public String refusal(BillingProduct product, UUID userId) {
        Policy policy = policies.resolve(userId).orElse(null);
        if (policy == null) {
            return "AI_PLAN_REQUIRED";
        }
        return allowed(product.config().get("allowed_llm_plans"), policy.plan().code()) ? null : "TOP_UP_NOT_ALLOWED";
    }

    /** (pure, tested) */
    static boolean allowed(Object allowedPlans, String plan) {
        return !(allowedPlans instanceof List<?> l) || l.isEmpty() || l.contains(plan);
    }

    @Override
    public void onOrderPaid(Order order) {
        Map<String, Object> config = config(order);
        long credits = ((Number) config.get("credits_micro_eur")).longValue();
        int days = config.get("validity_days") instanceof Number d ? d.intValue() : 365;
        Instant expires = clock.instant().plus(Duration.ofDays(days));
        if (wallet.grant(order.userId(), Wallet.Source.PURCHASE, credits, expires, order.id(), null, null) != null) {
            Map<String, String> params = new java.util.HashMap<>(Map.of("amount", CreditMail.euros(credits),
                    "date", DAY.format(expires)));
            if (!order.livemode()) {
                params.put("testMode", "1");   // a billing tester's purchase (MailTemplates marks it « [TEST] »)
            }
            mail.send(order.userId(), Template.LLM_CREDITS_ADDED, params);
        }
    }

    @Override
    public void onOrderRefunded(Order order, int refundedCents, boolean forced) {
        Wallet.Lot lot = wallet.lotOfOrder(order.id()).orElse(null);
        if (lot == null) {
            return;
        }
        long credits = refundCredits(lot.credits(), refundedCents, order.totalCents());
        long taken = wallet.takeFromLot(lot.id(), credits, "REFUND", order.id(), null, "refund");
        if (forced && credits > taken) {
            wallet.debt(lot.userId(), -(credits - taken), "REFUND", order.id(), null, "refund forced beyond what remained");
        }
    }

    /** The credits matching a refunded share of the price, rounded up. (pure, tested) */
    static long refundCredits(long credits, long refundedCents, long totalCents) {
        if (totalCents <= 0) {
            return credits;
        }
        return Math.min(credits, (credits * refundedCents + totalCents - 1) / totalCents);
    }

    @Override
    public void onDispute(Order order, DisputeState state) {
        wallet.lotOfOrder(order.id()).ifPresent(lot -> {
            switch (state) {
                case OPENED -> wallet.freeze(lot.id(), true);
                case WON -> wallet.freeze(lot.id(), false);
                case LOST -> wallet.takeFromLot(lot.id(), lot.credits(), "DISPUTE_LOST", order.id(), null, "dispute lost");
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> config(Order order) {
        Object c = order.productSnapshot().get("config");
        return c instanceof Map<?, ?> m ? (Map<String, Object>) m : order.product().config();
    }
}
