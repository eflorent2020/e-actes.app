package fr.alex_app.api.billing;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The payment provider (CONCEPTION-facturation.md §F8): `alex.billing.provider` (`fake`, `stripe`, `disabled`),
 * its secret key (restricted rights), the webhook signing secret, and the mode (`test` / `live`, checked against
 * every event). Infrastructure secrets only: everything else is in the database.
 */
@ConfigurationProperties("alex.billing")
public record BillingProperties(String provider, String secretKey, String webhookSecret, String mode, String masterKey) {

    public boolean enabled() {
        return provider != null && !provider.isBlank() && !"disabled".equalsIgnoreCase(provider);
    }

    public boolean live() {
        return "live".equalsIgnoreCase(mode);
    }
}
