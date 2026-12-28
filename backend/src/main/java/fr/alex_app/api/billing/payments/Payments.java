package fr.alex_app.api.billing.payments;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.springframework.http.HttpStatus;

import fr.alex_app.api.common.ApiException;

/**
 * The two payment channels (MODOP-Stripe.md): live for every account, test for the billing testers (roles ADMIN
 * and BILLING_TESTER), who always pay in test. Either may be off: `503 BILLING_DISABLED` for whoever it serves.
 */
public class Payments {

    public static final String TESTER = "BILLING_TESTER";

    private final PaymentProvider live;
    private final PaymentProvider test;
    private final BooleanSupplier open;

    /** `open`: the sales switch (billing.payments.open) — closed, the live channel sells to no client. */
    public Payments(PaymentProvider live, PaymentProvider test, BooleanSupplier open) {
        this.live = live;
        this.test = test;
        this.open = open;
    }

    /** A billing tester: an admin, or an account given BILLING_TESTER. */
    public static boolean tester(Collection<String> roles) {
        return roles != null && (roles.contains("ADMIN") || roles.contains(TESTER));
    }

    /** The channel of an account: test for the testers, live for the others; empty when off or closed. */
    public Optional<PaymentProvider> forRoles(Collection<String> roles) {
        return tester(roles) ? Optional.ofNullable(test) : liveForSale();
    }

    /** The live channel, when it is on and the sales are open. */
    public Optional<PaymentProvider> liveForSale() {
        return live().filter(p -> open.getAsBoolean());
    }

    public PaymentProvider provider(Collection<String> roles) {
        return forRoles(roles).orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BILLING_DISABLED",
                "Payments are not open."));
    }

    public Optional<PaymentProvider> live() {
        return Optional.ofNullable(live);
    }

    public Optional<PaymentProvider> test() {
        return Optional.ofNullable(test);
    }

    /** The channels that are on, live first. */
    public List<PaymentProvider> all() {
        List<PaymentProvider> out = new ArrayList<>();
        if (live != null) {
            out.add(live);
        }
        if (test != null) {
            out.add(test);
        }
        return out;
    }

    /** By stored code (`STRIPE_TEST`) or webhook path (`stripe-test`). */
    public Optional<PaymentProvider> byCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String wanted = code.strip().replace('-', '_').toUpperCase(Locale.ROOT);
        return all().stream().filter(p -> p.code().equals(wanted)).findFirst();
    }
}
