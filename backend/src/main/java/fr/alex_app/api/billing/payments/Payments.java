package fr.alex_app.api.billing.payments;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import fr.alex_app.api.common.ApiException;

/** The configured payment provider, or `503 BILLING_DISABLED` when payments are off. */
@Component
public class Payments {

    private final ObjectProvider<PaymentProvider> providers;

    public Payments(ObjectProvider<PaymentProvider> providers) {
        this.providers = providers;
    }

    public PaymentProvider provider() {
        return optional().orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BILLING_DISABLED",
                "Payments are not open."));
    }

    public Optional<PaymentProvider> optional() {
        return Optional.ofNullable(providers.getIfAvailable());
    }

    public Optional<PaymentProvider> byCode(String code) {
        return optional().filter(p -> p.code().equalsIgnoreCase(code));
    }
}
