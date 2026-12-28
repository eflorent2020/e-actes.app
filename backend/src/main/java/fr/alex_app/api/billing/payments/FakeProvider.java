package fr.alex_app.api.billing.payments;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import fr.alex_app.api.billing.BillingProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A payment provider without money (CONCEPTION-facturation.md §F8): development and tests. It keeps its
 * checkouts, subscriptions and payments in memory and sends the same kind of signed events a real provider would,
 * through the same webhook processing (signature checked, idempotence, state machine). On either channel
 * (development, tests): its events carry the channel's `livemode`.
 */
public class FakeProvider implements PaymentProvider {

    public static final String SIGNATURE = "fake-signature";

    record CheckoutState(String id, boolean subscription, String orderId, String subscriptionRowId, String userId,
            String priceId, int amount, int trialDays) {
    }

    record SubscriptionState(String id, String rowId, String userId, String priceId, int amount, Instant periodEnd,
            String pendingPrice, int pendingAmount, Instant pendingAt, boolean cancelAtEnd) {

        SubscriptionState period(String price, int amount, Instant end) {
            return new SubscriptionState(id, rowId, userId, price, amount, end, null, 0, null, cancelAtEnd);
        }
    }

    record PaymentState(String id, String orderId, int amount, int refunded) {
    }

    private final Map<String, CheckoutState> checkouts = new ConcurrentHashMap<>();
    private final Map<String, SubscriptionState> subscriptions = new ConcurrentHashMap<>();
    private final Map<String, PaymentState> payments = new ConcurrentHashMap<>();
    private final Map<String, String> events = new ConcurrentHashMap<>();
    private final BillingProperties.Channel channel;
    private final Map<String, String> prices = new ConcurrentHashMap<>();
    private final ObjectProvider<PaymentEventProcessor> processor;
    private final JsonMapper json;
    private final Clock clock;
    private final String publicApi;

    public FakeProvider(BillingProperties.Channel channel, ObjectProvider<PaymentEventProcessor> processor,
            JsonMapper json, Clock clock, String publicApi) {
        this.channel = channel;
        this.processor = processor;
        this.json = json;
        this.clock = clock;
        this.publicApi = publicApi;
    }

    /** Whole seconds, as a provider's timestamps (and microseconds in PostgreSQL would round others). */
    private Instant now() {
        return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
    }

    @Override
    public String code() {
        return channel.code();
    }

    @Override
    public boolean live() {
        return channel.live();
    }

    /** Whether this fake holds that checkout, subscription or payment (two fakes: one per channel). */
    public boolean owns(String id) {
        return checkouts.containsKey(id) || subscriptions.containsKey(id) || payments.containsKey(id);
    }

    @Override
    public String ensurePrice(PriceSpec spec) {
        return prices.computeIfAbsent(spec.priceId(), k -> (channel.live() ? "fprice_" : "fprice_test_") + k);
    }

    @Override
    public void archivePrice(String externalPriceRef) {
        prices.values().remove(externalPriceRef);
    }

    @Override
    public String upsertCustomer(String existingId, String email, Map<String, Object> billing) {
        return existingId != null ? existingId : "fcus_" + UUID.randomUUID();
    }

    @Override
    public Checkout createCheckout(String orderId, String customerId, String externalPriceRef, int amountTtcCents,
            String description, String successUrl, String cancelUrl) {
        String id = "fcs_" + UUID.randomUUID();
        checkouts.put(id, new CheckoutState(id, false, orderId, null, null, null, amountTtcCents, 0));
        return new Checkout(id, publicApi + "/payments/fake/checkout/" + id, now().plus(Duration.ofHours(24)));
    }

    @Override
    public Checkout createSubscriptionCheckout(String subscriptionRowId, String userId, String customerId,
            String priceId, String externalPriceRef, int amountTtcCents, int trialDays, boolean requirePaymentMethod,
            String successUrl, String cancelUrl) {
        String id = "fcs_" + UUID.randomUUID();
        checkouts.put(id, new CheckoutState(id, true, null, subscriptionRowId, userId, priceId, amountTtcCents, trialDays));
        return new Checkout(id, publicApi + "/payments/fake/checkout/" + id, now().plus(Duration.ofHours(24)));
    }

    /** The prorated amount of an upgrade: here the whole difference, unless the test set `nextProration`. */
    private volatile Integer nextProration;

    public void nextProration(Integer cents) {
        this.nextProration = cents;
    }

    @Override
    public void changeSubscription(String subscriptionId, String newPriceId, String externalPriceRef,
            int newAmountTtcCents, boolean prorate) {
        SubscriptionState s = subscription(subscriptionId);
        Integer forced = nextProration;
        nextProration = null;
        int proration = !prorate ? 0 : forced != null ? forced : Math.max(0, newAmountTtcCents - s.amount());
        subscriptions.put(s.id(), new SubscriptionState(s.id(), s.rowId(), s.userId(), newPriceId, newAmountTtcCents,
                s.periodEnd(), null, 0, null, s.cancelAtEnd()));
        afterCommit(() -> emit("subscription.changed", Map.of("subscription", s.id(), "price", newPriceId,
                "amount", proration, "currency", "EUR")));
    }

    @Override
    public void scheduleChange(String subscriptionId, String newPriceId, String externalPriceRef,
            int newAmountTtcCents, Instant at) {
        SubscriptionState s = subscription(subscriptionId);
        subscriptions.put(s.id(), new SubscriptionState(s.id(), s.rowId(), s.userId(), s.priceId(), s.amount(),
                s.periodEnd(), newPriceId, newAmountTtcCents, at, s.cancelAtEnd()));
    }

    @Override
    public void extendTrial(String subscriptionId, Instant newEnd) {
        SubscriptionState s = subscription(subscriptionId);
        subscriptions.put(s.id(), new SubscriptionState(s.id(), s.rowId(), s.userId(), s.priceId(), s.amount(), newEnd,
                s.pendingPrice(), s.pendingAmount(), s.pendingAt(), s.cancelAtEnd()));
    }

    @Override
    public void cancelSubscription(String subscriptionId, boolean atPeriodEnd) {
        if (atPeriodEnd) {
            SubscriptionState s = subscription(subscriptionId);
            subscriptions.put(s.id(), new SubscriptionState(s.id(), s.rowId(), s.userId(), s.priceId(), s.amount(),
                    s.periodEnd(), s.pendingPrice(), s.pendingAmount(), s.pendingAt(), true));
        } else if (subscriptions.containsKey(subscriptionId)) {
            afterCommit(() -> emit("subscription.canceled", Map.of("subscription", subscriptionId)));
        }
    }

    @Override
    public String portalUrl(String customerId, String returnUrl) {
        return publicApi + "/payments/fake/portal/" + customerId;
    }

    @Override
    public void refund(String paymentId, int amountCents) {
        PaymentState p = payments.get(paymentId);
        if (p == null) {
            throw new IllegalArgumentException("unknown payment " + paymentId);
        }
        PaymentState after = new PaymentState(p.id(), p.orderId(), p.amount(), Math.min(p.amount(), p.refunded() + amountCents));
        payments.put(p.id(), after);
        afterCommit(() -> emit("charge.refunded", Map.of("payment", p.id(), "order", p.orderId(),
                "amount", after.refunded())));
    }

    @Override
    public PaymentEvent verify(String rawBody, Map<String, String> headers) {
        String signature = headers.get(SIGNATURE);
        if (signature == null || !MessageDigest.isEqual(sign(rawBody).getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII))) {
            throw new SecurityException("bad signature");
        }
        return translate(rawBody);
    }

    @Override
    public PaymentEvent translate(String rawBody) {
        JsonNode e = json.readTree(rawBody);
        JsonNode d = e.path("data");
        return new PaymentEvent(e.path("id").asString(), e.path("type").asString(), kind(e.path("type").asString()),
                e.path("livemode").asBoolean(false), text(d, "checkout"), text(d, "payment"), text(d, "subscription"),
                text(d, "order"), text(d, "user"), text(d, "price"), d.has("amount") ? d.path("amount").asLong() : null,
                d.has("currency") ? d.path("currency").asString() : "EUR", time(d, "period_start"),
                time(d, "period_end"), time(d, "trial_end"), text(d, "link"));
    }

    @Override
    public String fetchEvent(String eventId) {
        return events.get(eventId);
    }

    @Override
    public Map<String, Object> checkPrice(String externalPriceRef) {
        return externalPriceRef == null ? Map.of() : Map.of("ref", externalPriceRef, "active", true);
    }

    @Override
    public Map<String, Object> healthCheck() {
        return Map.of("ok", true, "provider", code(), "mode", channel.live() ? "live" : "test");
    }

    // --- the fake's own page and test commands (FakeProviderController)

    /** Pay, refuse, abandon or start a SEPA debit on a checkout page. */
    public void checkoutAction(String checkoutId, String action) {
        CheckoutState c = checkouts.get(checkoutId);
        if (c == null) {
            throw new IllegalArgumentException("unknown checkout");
        }
        Instant now = now();
        switch (action) {
            // a subscription's page refused or abandoned: nothing started (the unfinished row is replaced later)
            case "abandon" -> {
                if (!c.subscription()) {
                    emit("checkout.expired", Map.of("checkout", c.id(), "order", c.orderId()));
                }
            }
            case "refuse" -> {
                if (!c.subscription()) {
                    emit("payment.failed", Map.of("checkout", c.id(), "order", c.orderId()));
                }
            }
            case "sepa" -> {
                if (!c.subscription()) {
                    emit("payment.processing", Map.of("checkout", c.id(), "order", c.orderId()));
                }
            }
            case "pay" -> {
                if (!c.subscription()) {
                    String payment = "fpay_" + UUID.randomUUID();
                    payments.put(payment, new PaymentState(payment, c.orderId(), c.amount(), 0));
                    emit("payment.succeeded", Map.of("checkout", c.id(), "order", c.orderId(), "payment", payment,
                            "amount", c.amount(), "currency", "EUR"));
                } else {
                    String sub = "fsub_" + UUID.randomUUID();
                    Map<String, Object> data = new LinkedHashMap<>(Map.of("checkout", c.id(), "subscription", sub,
                            "user", c.userId(), "price", c.priceId(), "amount", c.amount(), "currency", "EUR"));
                    if (c.trialDays() > 0) {
                        Instant trialEnd = now.plus(Duration.ofDays(c.trialDays()));
                        subscriptions.put(sub, new SubscriptionState(sub, c.subscriptionRowId(), c.userId(), c.priceId(),
                                c.amount(), trialEnd, null, 0, null, false));
                        data.put("trial_end", trialEnd.toString());
                        emit("subscription.trial_started", data);
                    } else {
                        Instant end = now.atOffset(ZoneOffset.UTC).plusMonths(1).toInstant();
                        subscriptions.put(sub, new SubscriptionState(sub, c.subscriptionRowId(), c.userId(), c.priceId(),
                                c.amount(), end, null, 0, null, false));
                        data.put("period_start", now.toString());
                        data.put("period_end", end.toString());
                        emit("subscription.activated", data);
                    }
                }
            }
            default -> throw new IllegalArgumentException("unknown action " + action);
        }
    }

    /**
     * Test commands on a subscription: convert (end of trial), renew (next period), past-due, cancel (now),
     * action-required (3-D Secure), processing (SEPA debit started). A subscription set to end at the period's end
     * is canceled instead of converted or renewed, as the provider would.
     */
    public void subscriptionAction(String subscriptionId, String action) {
        SubscriptionState s = subscription(subscriptionId);
        Instant start = s.periodEnd();
        Instant end = start.atOffset(ZoneOffset.UTC).plusMonths(1).toInstant();
        boolean switches = s.pendingPrice() != null && !start.isBefore(s.pendingAt());
        String price = switches ? s.pendingPrice() : s.priceId();
        int amount = switches ? s.pendingAmount() : s.amount();
        Map<String, Object> period = Map.of("subscription", s.id(), "price", price, "amount", amount,
                "currency", "EUR", "period_start", start.toString(), "period_end", end.toString());
        switch (action) {
            case "convert", "renew" -> {
                if (s.cancelAtEnd()) {
                    subscriptions.remove(s.id());
                    emit("subscription.canceled", Map.of("subscription", s.id()));
                    return;
                }
                subscriptions.put(s.id(), s.period(price, amount, end));
                emit(action.equals("convert") ? "subscription.activated" : "invoice.paid", period);
            }
            case "past-due" -> emit("invoice.payment_failed", Map.of("subscription", s.id()));
            case "cancel" -> {
                subscriptions.remove(s.id());
                emit("subscription.canceled", Map.of("subscription", s.id()));
            }
            case "action-required" -> emit("invoice.payment_action_required", Map.of("subscription", s.id(),
                    "link", publicApi + "/payments/fake/pay/" + s.id()));
            case "processing" -> emit("invoice.processing", Map.of("subscription", s.id()));
            default -> throw new IllegalArgumentException("unknown action " + action);
        }
    }

    /** Test commands on a payment: dispute-open, dispute-won, dispute-lost. */
    public void paymentAction(String paymentId, String action) {
        PaymentState p = payments.get(paymentId);
        if (p == null) {
            throw new IllegalArgumentException("unknown payment");
        }
        String type = switch (action) {
            case "dispute-open" -> "charge.dispute.created";
            case "dispute-won" -> "charge.dispute.won";
            case "dispute-lost" -> "charge.dispute.lost";
            default -> throw new IllegalArgumentException("unknown action " + action);
        };
        emit(type, Map.of("payment", p.id(), "order", p.orderId(), "amount", p.amount()));
    }

    /** Builds, signs and delivers an event to the webhook processing, as the provider would over HTTP. */
    String emit(String type, Map<String, Object> data) {
        String id = "fevt_" + UUID.randomUUID();
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("id", id);
        event.put("type", type);
        event.put("livemode", channel.live());
        event.put("data", data);
        String body = json.writeValueAsString(event);
        events.put(id, body);
        processor.getObject().receive(code(), body, Map.of(SIGNATURE, sign(body)));
        return id;
    }

    public String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            String secret = channel.webhookSecret() == null || channel.webhookSecret().isBlank() ? "fake-dev-secret"
                    : channel.webhookSecret();
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The fake's event type → the normalized kind. (pure, tested) */
    static PaymentEvent.Kind kind(String type) {
        return switch (type) {
            case "checkout.completed" -> PaymentEvent.Kind.CHECKOUT_COMPLETED;
            case "payment.succeeded" -> PaymentEvent.Kind.PAYMENT_SUCCEEDED;
            case "payment.failed" -> PaymentEvent.Kind.PAYMENT_FAILED;
            case "checkout.expired" -> PaymentEvent.Kind.CHECKOUT_EXPIRED;
            case "charge.refunded" -> PaymentEvent.Kind.REFUNDED;
            case "charge.dispute.created" -> PaymentEvent.Kind.DISPUTE_OPENED;
            case "charge.dispute.won" -> PaymentEvent.Kind.DISPUTE_WON;
            case "charge.dispute.lost" -> PaymentEvent.Kind.DISPUTE_LOST;
            case "subscription.trial_started" -> PaymentEvent.Kind.TRIAL_STARTED;
            case "subscription.activated" -> PaymentEvent.Kind.SUBSCRIPTION_ACTIVATED;
            case "invoice.paid" -> PaymentEvent.Kind.RENEWED;
            case "subscription.changed" -> PaymentEvent.Kind.CHANGED;
            case "invoice.payment_failed" -> PaymentEvent.Kind.PAST_DUE;
            case "subscription.canceled" -> PaymentEvent.Kind.CANCELED;
            case "invoice.payment_action_required" -> PaymentEvent.Kind.PAYMENT_ACTION_REQUIRED;
            case "invoice.processing", "payment.processing" -> PaymentEvent.Kind.PAYMENT_PROCESSING;
            default -> PaymentEvent.Kind.IGNORED;
        };
    }

    private SubscriptionState subscription(String id) {
        SubscriptionState s = subscriptions.get(id);
        if (s == null) {
            throw new IllegalArgumentException("unknown subscription " + id);
        }
        return s;
    }

    /** As the provider would: its event comes after our call succeeded, and its failure is not ours to report. */
    private static void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        r.run();
                    } catch (RuntimeException e) {
                        org.slf4j.LoggerFactory.getLogger(FakeProvider.class).warn("fake event failed: {}", e.toString());
                    }
                }
            });
        } else {
            r.run();
        }
    }

    private static String text(JsonNode d, String field) {
        JsonNode v = d.get(field);
        return v == null || v.isNull() || v.asString().isEmpty() ? null : v.asString();
    }

    private static Instant time(JsonNode d, String field) {
        String v = text(d, field);
        return v == null ? null : Instant.parse(v);
    }

}
