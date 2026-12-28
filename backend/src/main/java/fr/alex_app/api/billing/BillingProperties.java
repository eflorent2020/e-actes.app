package fr.alex_app.api.billing;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The payment channels (CONCEPTION-facturation.md §F8, MODOP-Stripe.md): the **live** channel
 * (`alex.billing.provider`, its secret key, webhook secret) for every account, and the **test** channel
 * (`alex.billing.test.*`) for the billing testers (roles ADMIN, BILLING_TESTER). Each is `fake`, `stripe` or
 * `disabled`. The `fake` provider (no money) needs `fakeAllowed` (development, tests): never in production.
 * Infrastructure secrets only: everything else is in the database.
 */
@ConfigurationProperties("alex.billing")
public record BillingProperties(String provider, String secretKey, String webhookSecret, String masterKey,
        boolean fakeAllowed, Stripe stripe, Test test) {

    /**
     * Stripe, both channels: API base (tests point it to a local fake), the live customer portal configuration,
     * the live webhook URL (the test one is the same with `-test`), `termsConsent` (Stripe's own terms checkbox,
     * the terms URL set first in Stripe's public details) and `paymentMethods` (CGUV art. 4.2: card, SEPA).
     */
    public record Stripe(String apiBase, String portalConfiguration, String webhookUrl, boolean termsConsent,
            java.util.List<String> paymentMethods) {
        public Stripe {
            apiBase = apiBase == null || apiBase.isBlank() ? "https://api.stripe.com" : apiBase.replaceAll("/+$", "");
            paymentMethods = paymentMethods == null ? java.util.List.of()
                    : paymentMethods.stream().map(String::strip).filter(m -> !m.isEmpty()).toList();
        }
    }

    /** The test channel: its provider, the test account's key, webhook secret and portal configuration. */
    public record Test(String provider, String secretKey, String webhookSecret, String portalConfiguration) {
    }

    /** One channel, as the providers see it. `code` is stored with every order, subscription, customer, event. */
    public record Channel(String code, boolean live, String provider, String secretKey, String webhookSecret,
            String portalConfiguration, String webhookUrl) {

        public boolean enabled() {
            return provider != null && !provider.isBlank() && !"disabled".equalsIgnoreCase(provider);
        }
    }

    public BillingProperties {
        stripe = stripe == null ? new Stripe(null, null, null, false, null) : stripe;
        test = test == null ? new Test(null, null, null, null) : test;
    }

    public Channel liveChannel() {
        return channel(true, provider, secretKey, webhookSecret, stripe.portalConfiguration());
    }

    public Channel testChannel() {
        return channel(false, test.provider(), test.secretKey(), test.webhookSecret(), test.portalConfiguration());
    }

    private Channel channel(boolean live, String provider, String key, String secret, String portal) {
        String base = provider == null ? "" : provider.strip().toUpperCase(java.util.Locale.ROOT);
        String url = stripe.webhookUrl() == null ? null : live ? stripe.webhookUrl() : stripe.webhookUrl() + "-test";
        return new Channel(live ? base : base + "_TEST", live, provider, key, secret, portal, url);
    }

    /** A provider code of the test channel (`STRIPE_TEST`, `FAKE_TEST`). */
    public static boolean testCode(String code) {
        return code != null && code.endsWith("_TEST");
    }
}
