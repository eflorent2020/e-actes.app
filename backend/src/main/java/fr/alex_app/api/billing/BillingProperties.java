package fr.alex_app.api.billing;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The payment provider (CONCEPTION-facturation.md §F8): `alex.billing.provider` (`fake`, `stripe`, `disabled`),
 * its secret key (restricted rights), the webhook signing secret, and the mode (`test` / `live`, checked against
 * every event). Infrastructure secrets only: everything else is in the database.
 */
@ConfigurationProperties("alex.billing")
public record BillingProperties(String provider, String secretKey, String webhookSecret, String mode, String masterKey,
        Stripe stripe) {

    /**
     * Stripe (lot 8): API base (tests point it to a local fake), customer portal configuration, webhook URL, and
     * `termsConsent`: the payment page also asks to accept the terms of service (their URL must first be set in
     * Stripe's public business details, or Stripe refuses the session), and `paymentMethods`: the only means of
     * payment offered on the payment page (CGUV art. 4.2: card and SEPA direct debit; each must be enabled in Stripe).
     */
    public record Stripe(String apiBase, String portalConfiguration, String webhookUrl, boolean termsConsent,
            java.util.List<String> paymentMethods) {
        public Stripe {
            apiBase = apiBase == null || apiBase.isBlank() ? "https://api.stripe.com" : apiBase.replaceAll("/+$", "");
            paymentMethods = paymentMethods == null ? java.util.List.of()
                    : paymentMethods.stream().map(String::strip).filter(m -> !m.isEmpty()).toList();
        }
    }

    public BillingProperties {
        stripe = stripe == null ? new Stripe(null, null, null, false, null) : stripe;
    }

    public boolean enabled() {
        return provider != null && !provider.isBlank() && !"disabled".equalsIgnoreCase(provider);
    }

    public boolean live() {
        return "live".equalsIgnoreCase(mode);
    }
}
