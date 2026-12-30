package fr.alex_app.api.billing.checkout;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.BillingRepository;
import fr.alex_app.api.billing.BillingMail;
import fr.alex_app.api.billing.BillingTerms;
import fr.alex_app.api.billing.BillingSettings;
import fr.alex_app.api.billing.catalog.BillingPrice;
import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.catalog.ProductRepository;
import fr.alex_app.api.billing.checkout.OrderRepository.Order;
import fr.alex_app.api.billing.checkout.OrderRepository.Status;
import fr.alex_app.api.billing.fulfillment.Fulfillment;
import fr.alex_app.api.billing.fulfillment.FulfillmentRegistry;
import fr.alex_app.api.billing.invoicing.FacturX;
import fr.alex_app.api.billing.invoicing.InvoiceService;
import fr.alex_app.api.billing.payments.CustomerSync;
import fr.alex_app.api.billing.payments.Outcome;
import fr.alex_app.api.billing.payments.PaymentEvent;
import fr.alex_app.api.billing.payments.PaymentProvider;
import fr.alex_app.api.billing.payments.Payments;
import fr.alex_app.api.billing.subscription.SubscriptionService;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.RateLimiter;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * Buying (CONCEPTION-facturation.md §F5, §F7): the checks before a payment page, the order's life from the
 * provider's verified events (fulfillments, invoice and email in the event's transaction), refunds and disputes.
 */
@Service
public class CheckoutService {

    /** `termsVersion`: the version of the general terms the buyer accepted ({@link BillingTerms#VERSION}). */
    public record CheckoutRequest(UUID priceId, Boolean trial, String termsVersion) {
    }

    public record CheckoutResponse(UUID orderId, UUID subscriptionId, String checkoutUrl) {
    }

    public record RefundRequest(Integer amountCents, String reason, Boolean force) {
    }

    /** What the account sees of an order: no provider identifier. */
    public record OrderView(UUID id, String product, String status, int amountHtCents, int vatCents, int totalCents,
            int refundedCents, Instant createdAt, Instant paidAt, UUID invoiceId) {
    }

    private final OrderRepository orders;
    private final ProductRepository products;
    private final BillingRepository profiles;
    private final FulfillmentRegistry fulfillments;
    private final InvoiceService invoices;
    private final SubscriptionService subscriptions;
    private final Payments payments;
    private final CustomerSync customers;
    private final AppSettings settings;
    private final RateLimiter limiter;
    private final BillingMail mail;
    private final AdminEvents events;
    private final AlexProperties properties;
    private final Clock clock;

    public CheckoutService(OrderRepository orders, ProductRepository products, BillingRepository profiles,
            FulfillmentRegistry fulfillments, InvoiceService invoices, SubscriptionService subscriptions,
            Payments payments, CustomerSync customers, AppSettings settings, RateLimiter limiter, BillingMail mail,
            AdminEvents events, AlexProperties properties, Clock clock) {
        this.orders = orders;
        this.products = products;
        this.profiles = profiles;
        this.fulfillments = fulfillments;
        this.invoices = invoices;
        this.subscriptions = subscriptions;
        this.payments = payments;
        this.customers = customers;
        this.settings = settings;
        this.limiter = limiter;
        this.mail = mail;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ checkout

    @Transactional
    public CheckoutResponse checkout(UUID userId, List<String> roles, CheckoutRequest r) {
        limiter.check("checkout:" + userId, 10, Duration.ofMinutes(10));
        if (r == null || r.priceId() == null) {
            throw ApiException.validation("priceId", "REQUIRED", "A price.");
        }
        if (r.termsVersion() == null || r.termsVersion().isBlank()) {
            throw ApiException.validation("termsVersion", "TERMS_NOT_ACCEPTED", "Accept the general terms of sale.");
        }
        if (!BillingTerms.VERSION.equals(r.termsVersion())) {
            throw ApiException.validation("termsVersion", "TERMS_OUTDATED",
                    "The general terms of sale have changed: reload the page and accept the version in force.");
        }
        BillingPrice price = products.price(r.priceId()).filter(BillingPrice::active)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such price on sale."));
        BillingProduct product = products.product(price.productId()).filter(p -> p.active() && p.purchasable())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such product on sale."));
        if (!product.eligibleRoles().isEmpty() && product.eligibleRoles().stream().noneMatch(roles::contains)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ELIGIBLE", "This offer is not open to this account.");
        }
        for (Fulfillment f : fulfillments.of(product)) {
            String why = f.refusal(product, userId);
            if (why != null) {
                throw new ApiException(HttpStatus.CONFLICT, why, "This purchase is not possible for this account now.");
            }
        }
        Map<String, Object> buyer = buyer(userId);
        // the proof of acceptance, kept with the order or the subscription (a dispute, a change of terms)
        buyer.put("termsVersion", BillingTerms.VERSION);
        buyer.put("termsAcceptedAt", clock.instant().toString());
        invoices.seller(clock.instant()).orElseThrow(InvoiceService::notConfigured);
        // the account's channel: test for the billing testers, live for the others
        PaymentProvider provider = payments.provider(roles);
        String customer = customers.ensure(provider, userId);
        if (product.kind() == BillingProduct.Kind.SUBSCRIPTION) {
            var s = subscriptions.checkout(provider, customer, userId, product, price, Boolean.TRUE.equals(r.trial()), buyer);
            return new CheckoutResponse(null, s.id(), s.url());
        }
        if (Boolean.TRUE.equals(r.trial())) {
            throw ApiException.validation("trial", "NO_TRIAL", "A one-off purchase has no trial.");
        }
        if (orders.pending(userId) >= settings.number(BillingSettings.MAX_PENDING)) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_PENDING", "Several purchases already wait for payment.");
        }
        Instant now = clock.instant();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("code", product.code());
        snapshot.put("displayName", product.displayName());
        snapshot.put("config", product.config());
        snapshot.put("vatRateBp", price.vatRateBp());
        UUID orderId = orders.insert(userId, product.id(), price.id(), provider.code(), price.amountHtCents(),
                price.vatCents(), snapshot, buyer, now);
        String site = properties.publicUrl().toString().replaceAll("/+$", "");
        PaymentProvider.Checkout c = provider.createCheckout(orderId.toString(), customer, price.ref(provider.live()),
                price.amountHtCents() + price.vatCents(), product.displayName(),
                site + "/compte/achats?commande=" + orderId, site + "/compte/achats?commande=" + orderId + "&annule=1");
        Instant expiry = now.plus(settings.duration(BillingSettings.CHECKOUT_EXPIRY));
        orders.checkoutOpened(orderId, c.checkoutId(), c.expiresAt().isBefore(expiry) ? c.expiresAt() : expiry, now);
        return new CheckoutResponse(orderId, null, c.url());
    }

    /** The billing profile, required before any purchase (purchases between professionals). */
    public Map<String, Object> buyer(UUID userId) {
        var p = profiles.find(userId).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT,
                "BILLING_PROFILE_REQUIRED", "Fill in the billing profile (company, address, SIREN) first."));
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("company", p.company());
        b.put("address", p.address().toMap());
        b.put("siren", p.siren());
        if (p.siret() != null) {
            b.put("siret", p.siret());
        }
        if (p.vatNumber() != null) {
            b.put("vatNumber", p.vatNumber());
        }
        return b;
    }

    // ------------------------------------------------------------------ reading

    @Transactional(readOnly = true)
    public List<OrderView> forUser(UUID userId) {
        return orders.forUser(userId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public OrderView forUser(UUID userId, UUID orderId) {
        Order o = orders.find(orderId).filter(x -> userId.equals(x.userId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such order."));
        return view(o);
    }

    private OrderView view(Order o) {
        return new OrderView(o.id(), String.valueOf(o.productSnapshot().get("displayName")), o.status().name(),
                o.amountHtCents(), o.vatCents(), o.totalCents(), o.refundedCents(), o.createdAt(), o.paidAt(),
                invoices.forOrder(o.id()).map(InvoiceService.InvoiceRow::id).orElse(null));
    }

    // ------------------------------------------------------------------ events (inside the event's transaction)

    public boolean handles(PaymentEvent e) {
        return switch (e.kind()) {
            case PAYMENT_SUCCEEDED, PAYMENT_FAILED, CHECKOUT_EXPIRED, REFUNDED, DISPUTE_OPENED, DISPUTE_WON,
                    DISPUTE_LOST -> true;
            case CHECKOUT_COMPLETED, PAYMENT_PROCESSING -> e.subscriptionId() == null && e.orderId() != null
                    && !e.orderId().isEmpty();
            default -> false;
        };
    }

    public Outcome onEvent(PaymentEvent e) {
        if (subscriptionPayment(e)) {
            return subscriptionPaymentDisputedOrRefunded(e);
        }
        Order o;
        try {
            o = locate(e);
        } catch (Outcome.UnknownTarget unknown) {
            // a payment page that expired for an order we no longer have (test data deleted, e.g. the acceptance
            // cleanup): nothing was paid, nothing to undo — not a failure (it alerted the admins on every retry)
            if (e.kind() == PaymentEvent.Kind.CHECKOUT_EXPIRED) {
                return Outcome.ignored("expired checkout of an unknown " + unknown.getMessage());
            }
            throw unknown;
        }
        boolean full = e.kind() == PaymentEvent.Kind.REFUNDED && e.amountCents() != null && e.amountCents() >= o.totalCents();
        Status next = OrderStates.next(o.status(), e.kind(), full);
        if (next == null) {
            return Outcome.ignored(e.kind() + " in state " + o.status());
        }
        Instant now = clock.instant();
        BillingProduct product = products.product(o.productId()).orElseThrow();
        switch (e.kind()) {
            case CHECKOUT_COMPLETED, PAYMENT_PROCESSING -> orders.status(o.id(), next, now);
            case PAYMENT_SUCCEEDED -> {
                return paid(o, product, e, now);
            }
            case PAYMENT_FAILED -> {
                orders.status(o.id(), next, now);
                mail.send(o.userId(), Template.BILLING_PAYMENT_FAILED, "/compte/achats", Map.of("product", name(o)),
                        o.livemode());
            }
            case CHECKOUT_EXPIRED -> orders.status(o.id(), next, now);
            case REFUNDED -> {
                int delta = (int) Math.min(o.totalCents(), e.amountCents()) - o.refundedCents();
                if (delta <= 0) {
                    return Outcome.ignored("refund already counted");
                }
                fulfillments.of(product).forEach(f -> f.onOrderRefunded(fulfillmentOrder(o, product), delta, o.refundForce()));
                orders.refunded(o.id(), o.refundedCents() + delta, next, now);
                creditNote(o, delta, "remboursement");
                mail.send(o.userId(), Template.BILLING_REFUND_ISSUED, "/compte/factures",
                        Map.of("amount", euros(delta), "product", name(o)), o.livemode());
            }
            case DISPUTE_OPENED -> {
                fulfillments.of(product).forEach(f -> f.onDispute(fulfillmentOrder(o, product), Fulfillment.DisputeState.OPENED));
                orders.status(o.id(), next, now);
                events.emailAdmins(Template.BILLING_ADMIN_DISPUTE, Map.of("order", o.id().toString(),
                        "amount", euros(o.totalCents()), "state", "ouvert"), now);
            }
            case DISPUTE_WON -> {
                fulfillments.of(product).forEach(f -> f.onDispute(fulfillmentOrder(o, product), Fulfillment.DisputeState.WON));
                orders.status(o.id(), o.refundedCents() > 0 ? Status.PARTIALLY_REFUNDED : Status.PAID, now);
            }
            case DISPUTE_LOST -> {
                fulfillments.of(product).forEach(f -> f.onDispute(fulfillmentOrder(o, product), Fulfillment.DisputeState.LOST));
                int remaining = o.totalCents() - o.refundedCents();
                orders.refunded(o.id(), o.totalCents(), Status.REFUNDED, now);
                if (remaining > 0) {
                    creditNote(o, remaining, "litige perdu");
                }
                events.emailAdmins(Template.BILLING_ADMIN_DISPUTE, Map.of("order", o.id().toString(),
                        "amount", euros(o.totalCents()), "state", "perdu"), now);
            }
            default -> {
                return Outcome.ignored("not an order event");
            }
        }
        return Outcome.PROCESSED;
    }

    private Outcome paid(Order o, BillingProduct product, PaymentEvent e, Instant now) {
        if (e.amountCents() == null || e.amountCents() != o.totalCents() || !"EUR".equalsIgnoreCase(e.currency())) {
            events.emailAdmins(Template.BILLING_ADMIN_PAYMENT_ANOMALY, Map.of("target", "order " + o.id(),
                    "expected", euros(o.totalCents()), "received", e.amountCents() == null ? "?" : euros(e.amountCents())
                            + " " + e.currency()), now);
            return Outcome.ignored("amount or currency differs from the order");
        }
        orders.paid(o.id(), e.paymentId(), now);
        Order paid = orders.find(o.id()).orElseThrow();
        fulfillments.of(product).forEach(f -> f.onOrderPaid(fulfillmentOrder(paid, product)));
        int rate = ((Number) o.productSnapshot().getOrDefault("vatRateBp", 2000)).intValue();
        InvoiceService.InvoiceRow invoice = invoices.issue(new InvoiceService.Request(o.userId(), o.id(), null,
                o.buyerSnapshot(), List.of(new FacturX.Line(name(o), 1, o.amountHtCents(), rate)), now, null, null,
                o.livemode()));
        mail.send(o.userId(), Template.BILLING_ORDER_PAID, "/compte/factures",
                Map.of("product", name(o), "number", invoice.number(), "amount", euros(o.totalCents())), o.livemode());
        return Outcome.PROCESSED;
    }

    private void creditNote(Order o, int amount, String reason) {
        invoices.forOrder(o.id()).ifPresent(inv -> invoices.creditNote(inv.id(), amount, reason));
    }

    /** A dispute or a refund of a payment that is no order's: a subscription's invoice, paid through Stripe Billing. */
    private boolean subscriptionPayment(PaymentEvent e) {
        boolean disputeOrRefund = switch (e.kind()) {
            case REFUNDED, DISPUTE_OPENED, DISPUTE_WON, DISPUTE_LOST -> true;
            default -> false;
        };
        return disputeOrRefund && (e.orderId() == null || e.orderId().isEmpty()) && e.checkoutId() == null
                && e.paymentId() != null && orders.lockByPayment(e.paymentId()).isEmpty();
    }

    /**
     * The admins handle it by hand (CONCEPTION-facturation.md §F7: a subscription's refund does not withdraw the
     * right; the admin cancels if need be): told once, the event done (never FAILED, which Stripe would send again
     * for days). The test channel's (acceptance tests, billing testers) tells no one.
     */
    private Outcome subscriptionPaymentDisputedOrRefunded(PaymentEvent e) {
        if (e.livemode()) {
            String state = switch (e.kind()) {
                case DISPUTE_OPENED -> "ouvert";
                case DISPUTE_WON -> "gagné";
                case DISPUTE_LOST -> "perdu";
                default -> "remboursement";
            };
            events.emailAdmins(Template.BILLING_ADMIN_DISPUTE, Map.of("order", "paiement d'abonnement " + e.paymentId(),
                    "amount", e.amountCents() == null ? "?" : euros(e.amountCents().intValue()), "state", state),
                    clock.instant());
        }
        return Outcome.ignored("a subscription's payment (" + e.kind() + "): handled by the admins");
    }

    private Order locate(PaymentEvent e) {
        if (e.orderId() != null && !e.orderId().isEmpty()) {
            try {
                return orders.lock(UUID.fromString(e.orderId())).orElseThrow(() -> new Outcome.UnknownTarget("order " + e.orderId()));
            } catch (IllegalArgumentException bad) {
                throw new Outcome.UnknownTarget("order " + e.orderId());
            }
        }
        if (e.checkoutId() != null) {
            return orders.lockByCheckout(e.checkoutId()).orElseThrow(() -> new Outcome.UnknownTarget("checkout " + e.checkoutId()));
        }
        if (e.paymentId() != null) {
            return orders.lockByPayment(e.paymentId()).orElseThrow(() -> new Outcome.UnknownTarget("payment " + e.paymentId()));
        }
        throw new Outcome.UnknownTarget("event without an order");
    }

    // ------------------------------------------------------------------ admin

    /** Asks the provider for a refund; the order changes at its confirmation (REFUNDED event). */
    @Transactional
    public Order refund(UUID admin, UUID orderId, RefundRequest r) {
        Order o = orders.lock(orderId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such order."));
        if (o.status() != Status.PAID && o.status() != Status.PARTIALLY_REFUNDED) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_REFUNDABLE", "Only a paid order is refunded.");
        }
        int remaining = o.totalCents() - o.refundedCents();
        int amount = r == null || r.amountCents() == null ? remaining : r.amountCents();
        if (amount < 1 || amount > remaining) {
            throw ApiException.validation("amountCents", "OUT_OF_BOUNDS", "Between 1 and " + remaining + " cents.");
        }
        if (r == null || r.reason() == null || r.reason().isBlank()) {
            throw ApiException.validation("reason", "REQUIRED", "Why the refund.");
        }
        orders.refundForce(o.id(), Boolean.TRUE.equals(r.force()));
        payments.byCode(o.provider()).orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "BILLING_DISABLED", "The order's payment provider is not configured.")).refund(o.externalPaymentId(), amount);
        events.record(admin, "order:" + o.id(), "REFUND_REQUESTED", Map.of("amountCents", amount, "reason", r.reason(),
                "force", Boolean.TRUE.equals(r.force())), clock.instant());
        return orders.find(o.id()).orElseThrow();
    }

    /** Orders whose payment page was abandoned without the provider's expiry event. */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT5M")
    public void expireAbandoned() {
        orders.expire(clock.instant());
    }

    /** Purge of the test data: what the test channel's orders gave (AI credits) is taken back, as by a full refund. */
    @Transactional
    public int neutralizeTestOrders() {
        Instant now = clock.instant();
        int n = 0;
        for (Order o : orders.paidTest()) {
            BillingProduct product = products.product(o.productId()).orElseThrow();
            int remaining = o.totalCents() - o.refundedCents();
            if (remaining > 0) {
                fulfillments.of(product).forEach(f -> f.onOrderRefunded(fulfillmentOrder(o, product), remaining, true));
            }
            orders.refunded(o.id(), o.totalCents(), Status.REFUNDED, now);
            n++;
        }
        return n;
    }

    static Fulfillment.Order fulfillmentOrder(Order o, BillingProduct product) {
        return new Fulfillment.Order(o.id(), o.userId(), product, o.productSnapshot(), o.amountHtCents(), o.totalCents(),
                o.refundedCents(), o.paidAt(), o.livemode());
    }

    private static String name(Order o) {
        return String.valueOf(o.productSnapshot().get("displayName"));
    }

    public static String euros(long cents) {
        return String.format(java.util.Locale.FRANCE, "%.2f €", cents / 100.0);
    }
}
