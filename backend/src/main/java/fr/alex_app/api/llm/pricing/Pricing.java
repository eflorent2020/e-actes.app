package fr.alex_app.api.llm.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * What a request costs alex-app.fr and what the customer is debited (CONCEPTION-model-router.md §7.1, §8.1).
 * Prices are in micro-units of the provider's currency per million tokens; the exchange rate is micro-EUR per unit;
 * margin and plan factor are basis points (10 000 = ×1). Exact decimals, one rounding up to the micro-euro at the
 * end of each amount.
 */
public final class Pricing {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    private static final BigDecimal BP = BigDecimal.valueOf(10_000);

    /** Purchase prices of a route, with its margin and minimum charge. */
    public record Rates(long costInput, long costCachedInput, long costOutput, long fxMicroEurPerUnit, int marginBp,
            long minChargeMicroEur) {
    }

    /** Token counts as the provider bills them: `cached` is part of `prompt`, reasoning is part of `completion`. */
    public record Tokens(long prompt, long cached, long completion) {
    }

    public record Amount(long costMicroEur, long billedMicroEur) {
    }

    private Pricing() {
    }

    public static Amount price(Rates r, Tokens t, int planFactorBp) {
        long cached = Math.min(t.cached(), t.prompt());
        BigDecimal nativeMicroUnits = BigDecimal.valueOf(t.prompt() - cached).multiply(BigDecimal.valueOf(r.costInput()))
                .add(BigDecimal.valueOf(cached).multiply(BigDecimal.valueOf(r.costCachedInput())))
                .add(BigDecimal.valueOf(t.completion()).multiply(BigDecimal.valueOf(r.costOutput())))
                .divide(MILLION); // per Mtok → per token
        BigDecimal costEur = nativeMicroUnits.multiply(BigDecimal.valueOf(r.fxMicroEurPerUnit())).divide(MILLION);
        long cost = costEur.setScale(0, RoundingMode.CEILING).longValueExact();
        BigDecimal billed = costEur.multiply(BigDecimal.valueOf(r.marginBp())).multiply(BigDecimal.valueOf(planFactorBp))
                .divide(BP).divide(BP);
        long billedMicro = billed.setScale(0, RoundingMode.CEILING).longValueExact();
        boolean anything = t.prompt() + t.completion() > 0;
        return new Amount(cost, anything ? Math.max(billedMicro, r.minChargeMicroEur()) : billedMicro);
    }

    /** The customer's price per million tokens, in euros, as /models shows it (margin and plan factor applied). */
    public static BigDecimal customerEurPerMtok(long costPerMtok, long fxMicroEurPerUnit, int marginBp,
            int planFactorBp) {
        return BigDecimal.valueOf(costPerMtok).multiply(BigDecimal.valueOf(fxMicroEurPerUnit)).divide(MILLION)
                .multiply(BigDecimal.valueOf(marginBp)).multiply(BigDecimal.valueOf(planFactorBp)).divide(BP).divide(BP)
                .divide(MILLION).setScale(4, RoundingMode.CEILING).stripTrailingZeros();
    }

    /** A margin combined with a plan factor must not sell below cost. */
    public static boolean sellsAtLoss(int marginBp, int planFactorBp) {
        return (long) marginBp * planFactorBp < 10_000L * 10_000L;
    }
}
