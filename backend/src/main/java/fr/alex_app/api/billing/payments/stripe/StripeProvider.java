package fr.alex_app.api.billing.payments.stripe;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fr.alex_app.api.billing.BillingProperties;
import fr.alex_app.api.billing.payments.PaymentEvent;
import fr.alex_app.api.billing.payments.PaymentEvent.Kind;
import fr.alex_app.api.billing.payments.PaymentProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stripe (CONCEPTION-facturation.md §F8), over the JDK's HTTP client (no SDK: one dependency less, and the API
 * version is pinned here, not by a library upgrade). Stripe collects only: alex-app.fr issues the invoices, so
 * Stripe's own invoices and receipts are not emailed (account settings, DEPLOY.md) and the portal hides their
 * history. Stripe prices are the amounts charged, VAT included (Stripe Tax is not used).
 */
public class StripeProvider implements PaymentProvider {

    /** The API version every request and every webhook is read with. */
    public static final String API_VERSION = "2026-12-16.endive";
    static final Duration TOLERANCE = Duration.ofMinutes(5);
    private static final Logger log = LoggerFactory.getLogger(StripeProvider.class);

    private final BillingProperties properties;
    private final BillingProperties.Channel channel;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;

    /** One channel: the live one needs a live key, the test one a test key (never the other way round). */
    public StripeProvider(BillingProperties properties, BillingProperties.Channel channel, JsonMapper json, Clock clock) {
        String prefix = channel.live() ? "ALEX_PAYMENT_" : "ALEX_PAYMENT_TEST_";
        if (channel.secretKey() == null || channel.secretKey().isBlank()
                || channel.webhookSecret() == null || channel.webhookSecret().isBlank()) {
            throw new IllegalStateException("Stripe needs " + prefix + "SECRET_KEY and " + prefix + "WEBHOOK_SECRET");
        }
        boolean liveKey = channel.secretKey().startsWith("sk_live_") || channel.secretKey().startsWith("rk_live_");
        if (liveKey != channel.live()) {
            throw new IllegalStateException(prefix + "SECRET_KEY: a " + (channel.live() ? "live" : "test")
                    + " key is expected on the " + (channel.live() ? "live" : "test") + " channel");
        }
        this.properties = properties;
        this.channel = channel;
        this.json = json;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public String code() {
        return channel.code();
    }

    @Override
    public boolean live() {
        return channel.live();
    }

    // ------------------------------------------------------------------ outgoing

    private static final java.util.regex.Pattern POSTAL_CITY =
            java.util.regex.Pattern.compile("^(\\d{5})\\s+(.+)$");

    /**
     * The profile's free address (lines, French: « 4 rue…\n69002 Lyon ») as Stripe's fields: the last line
     * « 69002 Lyon » gives the postal code and the city, the first the street (line1), the others line2. A last line
     * without a postal code: lines only. (pure, tested)
     */
    static Map<String, String> address(String address) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        if (address == null || address.isBlank()) {
            return out;
        }
        List<String> lines = new java.util.ArrayList<>(address.lines().map(String::strip).filter(l -> !l.isEmpty()).toList());
        java.util.regex.Matcher m = POSTAL_CITY.matcher(lines.get(lines.size() - 1));
        String postal = null;
        String city = null;
        if (m.matches()) {
            postal = m.group(1);
            city = m.group(2).strip();
            lines.remove(lines.size() - 1);
        }
        if (!lines.isEmpty()) {
            out.put("line1", lines.get(0));
        }
        if (lines.size() > 1) {
            out.put("line2", String.join(", ", lines.subList(1, lines.size())));
        }
        if (postal != null) {
            out.put("postal_code", postal);
            out.put("city", city);
        }
        out.put("country", "FR");
        return out;
    }

    @Override
    public String upsertCustomer(String existingId, String email, Map<String, Object> billing) {
        Form f = new Form().add("email", email).add("name", str(billing.get("company")))
                .add("preferred_locales[0]", "fr").add("metadata[siren]", str(billing.get("siren")));
        if (billing.get("siret") != null) {
            f.add("metadata[siret]", str(billing.get("siret")));
        }
        address(str(billing.get("address"))).forEach((k, v) -> f.add("address[" + k + "]", v));
        JsonNode c = post(existingId == null ? "/v1/customers" : "/v1/customers/" + existingId, f, null);
        return c.path("id").asString();
    }

    @Override
    public Checkout createCheckout(String orderId, String customerId, String externalPriceRef, int amountTtcCents,
            String description, String successUrl, String cancelUrl) {
        Form f = new Form().add("mode", "payment").add("customer", customerId).add("client_reference_id", orderId)
                .add("success_url", successUrl).add("cancel_url", cancelUrl)
                .add("metadata[order_id]", orderId).add("payment_intent_data[metadata][order_id]", orderId)
                .add("expires_at", Long.toString(clock.instant().plus(Duration.ofHours(23)).getEpochSecond()))
                .add("line_items[0][quantity]", "1");
        if (externalPriceRef != null) {
            f.add("line_items[0][price]", externalPriceRef);
        } else {
            f.add("line_items[0][price_data][currency]", "eur")
                    .add("line_items[0][price_data][unit_amount]", Integer.toString(amountTtcCents))
                    .add("line_items[0][price_data][product_data][name]", description);
        }
        termsConsent(f);
        JsonNode s = post("/v1/checkout/sessions", f, "checkout-" + orderId);
        return new Checkout(s.path("id").asString(), s.path("url").asString(),
                Instant.ofEpochSecond(s.path("expires_at").asLong(clock.instant().plus(Duration.ofHours(23)).getEpochSecond())));
    }

    @Override
    public Checkout createSubscriptionCheckout(String subscriptionRowId, String userId, String customerId,
            String priceId, String externalPriceRef, int amountTtcCents, int trialDays, boolean requirePaymentMethod,
            String successUrl, String cancelUrl) {
        if (externalPriceRef == null) {
            throw new IllegalStateException("this price has no Stripe price (external_price_ref)");
        }
        Form f = new Form().add("mode", "subscription").add("customer", customerId)
                .add("client_reference_id", subscriptionRowId).add("success_url", successUrl).add("cancel_url", cancelUrl)
                .add("line_items[0][price]", externalPriceRef).add("line_items[0][quantity]", "1")
                .add("metadata[subscription_row]", subscriptionRowId)
                .add("subscription_data[metadata][subscription_row]", subscriptionRowId)
                .add("subscription_data[metadata][price_id]", priceId)
                .add("subscription_data[metadata][user_id]", userId);
        if (trialDays > 0) {
            f.add("subscription_data[trial_period_days]", Integer.toString(trialDays))
                    // the card asked at the start; no valid payment method at the end of the trial: canceled
                    .add("payment_method_collection", requirePaymentMethod ? "always" : "if_required")
                    .add("subscription_data[trial_settings][end_behavior][missing_payment_method]", "cancel");
        }
        termsConsent(f);
        JsonNode s = post("/v1/checkout/sessions", f, "subscription-" + subscriptionRowId);
        return new Checkout(s.path("id").asString(), s.path("url").asString(),
                Instant.ofEpochSecond(s.path("expires_at").asLong(clock.instant().plus(Duration.ofHours(24)).getEpochSecond())));
    }

    /** Stripe's own terms checkbox on the payment page, in addition to the site's (ALEX_STRIPE_TERMS_CONSENT). */
    private void termsConsent(Form f) {
        if (properties.stripe().termsConsent()) {
            f.add("consent_collection[terms_of_service]", "required");
        }
        // the means of payment of the terms (card, SEPA), not every method enabled on the account
        List<String> methods = properties.stripe().paymentMethods();
        for (int i = 0; i < methods.size(); i++) {
            f.add("allowed_payment_method_types[" + i + "]", methods.get(i));
        }
    }

    @Override
    public void changeSubscription(String subscriptionId, String newPriceId, String externalPriceRef,
            int newAmountTtcCents, boolean prorate) {
        JsonNode sub = get("/v1/subscriptions/" + subscriptionId);
        releaseSchedule(sub);
        Form f = new Form().add("items[0][id]", sub.path("items").path("data").path(0).path("id").asString())
                .add("items[0][price]", externalPriceRef).add("metadata[price_id]", newPriceId)
                // an upgrade: the prorated amount invoiced and charged at once (invoice.paid, subscription_update)
                .add("proration_behavior", prorate ? "always_invoice" : "none");
        if (prorate) {
            f.add("payment_behavior", "pending_if_incomplete");
        }
        post("/v1/subscriptions/" + subscriptionId, f, null);
    }

    /** A downgrade at the period's end: a schedule of two phases, released after the change. */
    @Override
    public void scheduleChange(String subscriptionId, String newPriceId, String externalPriceRef,
            int newAmountTtcCents, Instant at) {
        JsonNode sub = get("/v1/subscriptions/" + subscriptionId);
        if (newPriceId == null) {
            releaseSchedule(sub);
            return;
        }
        String schedule = sub.path("schedule").isString() ? sub.path("schedule").asString()
                : post("/v1/subscription_schedules", new Form().add("from_subscription", subscriptionId), null)
                        .path("id").asString();
        JsonNode current = sub.path("items").path("data").path(0);
        long start = current.path("current_period_start").asLong();
        Form f = new Form().add("end_behavior", "release")
                .add("phases[0][items][0][price]", current.path("price").path("id").asString())
                .add("phases[0][start_date]", Long.toString(start))
                .add("phases[0][end_date]", Long.toString(at.getEpochSecond()))
                .add("phases[0][proration_behavior]", "none")
                .add("phases[1][items][0][price]", externalPriceRef)
                .add("phases[1][metadata][price_id]", newPriceId)
                .add("phases[1][proration_behavior]", "none");
        String row = sub.path("metadata").path("subscription_row").asString(null);
        if (row != null) {
            f.add("phases[1][metadata][subscription_row]", row);
        }
        post("/v1/subscription_schedules/" + schedule, f, null);
    }

    private void releaseSchedule(JsonNode sub) {
        if (sub.path("schedule").isString()) {
            post("/v1/subscription_schedules/" + sub.path("schedule").asString() + "/release", new Form(), null);
        }
    }

    @Override
    public void extendTrial(String subscriptionId, Instant newEnd) {
        post("/v1/subscriptions/" + subscriptionId, new Form().add("trial_end", Long.toString(newEnd.getEpochSecond()))
                .add("proration_behavior", "none"), null);
    }

    @Override
    public void cancelSubscription(String subscriptionId, boolean atPeriodEnd) {
        if (atPeriodEnd) {
            post("/v1/subscriptions/" + subscriptionId, new Form().add("cancel_at_period_end", "true"), null);
        } else {
            send("DELETE", "/v1/subscriptions/" + subscriptionId, null, null);
        }
    }

    @Override
    public String portalUrl(String customerId, String returnUrl) {
        Form f = new Form().add("customer", customerId).add("return_url", returnUrl);
        String configuration = channel.portalConfiguration();
        if (configuration != null && !configuration.isBlank()) {
            f.add("configuration", configuration);
        }
        return post("/v1/billing_portal/sessions", f, null).path("url").asString();
    }

    @Override
    public void refund(String paymentId, int amountCents) {
        post("/v1/refunds", new Form().add("payment_intent", paymentId).add("amount", Integer.toString(amountCents)), null);
    }

    @Override
    public String fetchEvent(String eventId) {
        return send("GET", "/v1/events/" + eventId, null, null);
    }

    @Override
    public String ensurePrice(PriceSpec spec) {
        // the product (identifier = our code), its name kept in step
        JsonNode product = get("/v1/products?limit=1&ids%5B%5D=" + spec.productCode()).path("data").path(0);
        if (!product.isObject()) {
            post("/v1/products", new Form().add("id", spec.productCode()).add("name", spec.productName())
                    .add("metadata[code]", spec.productCode()), "product-" + spec.productCode());
        } else if (!spec.productName().equals(product.path("name").asString())) {
            post("/v1/products/" + spec.productCode(), new Form().add("name", spec.productName()), null);
        }
        String lookup = "alex-" + spec.priceId();
        JsonNode found = get("/v1/prices?limit=1&lookup_keys%5B%5D=" + lookup).path("data").path(0);
        if (found.isObject()) {
            return found.path("id").asString();
        }
        Form f = new Form().add("product", spec.productCode()).add("currency", "eur")
                .add("unit_amount", Integer.toString(spec.amountTtcCents())).add("tax_behavior", "inclusive")
                .add("lookup_key", lookup).add("nickname", spec.productName())
                .add("metadata[code]", spec.productCode()).add("metadata[price_id]", spec.priceId())
                .add("metadata[amount_ht_cents]", Integer.toString(spec.amountHtCents()))
                .add("metadata[vat_rate_bp]", Integer.toString(spec.vatRateBp()));
        if (!"NONE".equals(spec.interval())) {
            f.add("recurring[interval]", spec.interval().toLowerCase(java.util.Locale.ROOT));
        }
        return post("/v1/prices", f, "price-" + spec.priceId()).path("id").asString();
    }

    @Override
    public void archivePrice(String externalPriceRef) {
        if (externalPriceRef != null) {
            post("/v1/prices/" + externalPriceRef, new Form().add("active", "false"), null);
        }
    }

    @Override
    public Map<String, Object> checkPrice(String externalPriceRef) {
        if (externalPriceRef == null) {
            return Map.of();
        }
        JsonNode p = get("/v1/prices/" + externalPriceRef);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("amountTtcCents", p.path("unit_amount").asLong());
        out.put("currency", p.path("currency").asString("").toUpperCase(java.util.Locale.ROOT));
        out.put("interval", p.path("recurring").isObject()
                ? p.path("recurring").path("interval").asString().toUpperCase(java.util.Locale.ROOT) : "NONE");
        out.put("active", p.path("active").asBoolean());
        out.put("livemode", p.path("livemode").asBoolean());
        return out;
    }

    /** The key works and the webhook endpoint is declared, enabled, on our URL, with the event types we use. */
    @Override
    public Map<String, Object> healthCheck() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", code());
        out.put("apiVersion", API_VERSION);
        out.put("mode", channel.live() ? "live" : "test");
        out.put("webhookUrl", channel.webhookUrl());
        try {
            JsonNode endpoints = get("/v1/webhook_endpoints?limit=100");
            JsonNode mine = null;
            for (JsonNode e : endpoints.path("data")) {
                if (channel.webhookUrl().equals(e.path("url").asString())) {
                    mine = e;
                }
            }
            if (mine == null) {
                out.put("ok", false);
                out.put("problem", "no webhook endpoint for " + channel.webhookUrl());
                return out;
            }
            List<String> enabled = new ArrayList<>();
            mine.path("enabled_events").forEach(t -> enabled.add(t.asString()));
            List<String> missing = enabled.contains("*") ? List.of()
                    : StripeEvents.REQUIRED.stream().filter(t -> !enabled.contains(t)).toList();
            out.put("webhookStatus", mine.path("status").asString());
            out.put("webhookApiVersion", mine.path("api_version").asString(null));
            out.put("missingEvents", missing);
            out.put("ok", missing.isEmpty() && "enabled".equals(mine.path("status").asString())
                    && API_VERSION.equals(mine.path("api_version").asString(API_VERSION)));
        } catch (RuntimeException e) {
            out.put("ok", false);
            out.put("problem", e.getMessage());
        }
        return out;
    }

    // ------------------------------------------------------------------ incoming

    @Override
    public PaymentEvent verify(String rawBody, Map<String, String> headers) {
        if (!signatureValid(headers.get("stripe-signature"), rawBody, channel.webhookSecret(), clock.instant())) {
            throw new SecurityException("bad signature");
        }
        return translate(rawBody);
    }

    /** `Stripe-Signature: t=…,v1=…` — HMAC-SHA256 of `t.body`, within 5 minutes. (pure, tested) */
    static boolean signatureValid(String header, String body, String secret, Instant now) {
        if (header == null) {
            return false;
        }
        long t = -1;
        List<String> signatures = new ArrayList<>();
        for (String part : header.split(",")) {
            String[] kv = part.strip().split("=", 2);
            if (kv.length == 2 && kv[0].equals("t")) {
                try {
                    t = Long.parseLong(kv[1]);
                } catch (NumberFormatException e) {
                    return false;
                }
            } else if (kv.length == 2 && kv[0].equals("v1")) {
                signatures.add(kv[1]);
            }
        }
        if (t < 0 || signatures.isEmpty() || Math.abs(now.getEpochSecond() - t) > TOLERANCE.toSeconds()) {
            return false;
        }
        byte[] expected = hmac(secret, t + "." + body).getBytes(StandardCharsets.US_ASCII);
        return signatures.stream().anyMatch(s -> MessageDigest.isEqual(expected, s.getBytes(StandardCharsets.US_ASCII)));
    }

    static String hmac(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public PaymentEvent translate(String rawBody) {
        return StripeEvents.translate(json.readTree(rawBody));
    }

    // ------------------------------------------------------------------ HTTP

    private JsonNode get(String path) {
        return json.readTree(send("GET", path, null, null));
    }

    private JsonNode post(String path, Form form, String idempotencyKey) {
        return json.readTree(send("POST", path, form, idempotencyKey));
    }

    private String send(String method, String path, Form form, String idempotencyKey) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(properties.stripe().apiBase() + path))
                .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer " + channel.secretKey())
                .header("Stripe-Version", API_VERSION);
        if (idempotencyKey != null) {
            b.header("Idempotency-Key", idempotencyKey);
        }
        if (form != null) {
            b.header("Content-Type", "application/x-www-form-urlencoded")
                    .method(method, HttpRequest.BodyPublishers.ofString(form.encode()));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        try {
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() / 100 != 2) {
                String message = json.readTree(r.body()).path("error").path("message").asString("HTTP " + r.statusCode());
                log.warn("stripe {} {}: {} {}", method, path.replaceAll("/(cus|sub|pi|cs|sub_sched|price)_[A-Za-z0-9]+", "/$1_…"),
                        r.statusCode(), message);
                throw new IllegalStateException("Stripe: " + message);
            }
            return r.body();
        } catch (IOException e) {
            throw new IllegalStateException("Stripe unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }

    /** A form body, in order (Stripe reads nested keys from brackets). */
    static final class Form {
        private final List<String[]> fields = new ArrayList<>();

        Form add(String key, String value) {
            if (value != null) {
                fields.add(new String[] {key, value});
            }
            return this;
        }

        String encode() {
            StringBuilder s = new StringBuilder();
            for (String[] f : fields) {
                if (!s.isEmpty()) {
                    s.append('&');
                }
                s.append(URLEncoder.encode(f[0], StandardCharsets.UTF_8)).append('=')
                        .append(URLEncoder.encode(f[1], StandardCharsets.UTF_8));
            }
            return s.toString();
        }
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    static Kind kindOf(PaymentEvent e) {
        return e.kind();
    }
}
