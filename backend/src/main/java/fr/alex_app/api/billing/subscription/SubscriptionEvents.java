package fr.alex_app.api.billing.subscription;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import fr.alex_app.api.billing.BillingMail;
import fr.alex_app.api.billing.BillingSettings;
import fr.alex_app.api.billing.catalog.BillingPrice;
import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.catalog.ProductRepository;
import fr.alex_app.api.billing.fulfillment.Fulfillment;
import fr.alex_app.api.billing.fulfillment.FulfillmentRegistry;
import fr.alex_app.api.billing.invoicing.FacturX;
import fr.alex_app.api.billing.invoicing.InvoiceService;
import fr.alex_app.api.billing.payments.Outcome;
import fr.alex_app.api.billing.payments.PaymentEvent;
import fr.alex_app.api.billing.subscription.SubscriptionRepository.Status;
import fr.alex_app.api.billing.subscription.SubscriptionRepository.Subscription;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * A subscription's life from the payment provider's verified events (CONCEPTION-facturation.md §F6): trial,
 * activation, renewal, change of offer, unpaid, end; each in the event's transaction, its rights (fulfillments),
 * invoice and email with it. SubscriptionService handles the account's and the admin's requests.
 */
@Service
public class SubscriptionEvents {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(PARIS);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE).withZone(PARIS);

    private final SubscriptionRepository subscriptions;
    private final ProductRepository products;
    private final FulfillmentRegistry fulfillments;
    private final InvoiceService invoices;
    private final AppSettings settings;
    private final BillingMail mail;
    private final AdminEvents events;
    private final AlexProperties properties;
    private final Clock clock;

    public SubscriptionEvents(SubscriptionRepository subscriptions, ProductRepository products,
            FulfillmentRegistry fulfillments, InvoiceService invoices, AppSettings settings, BillingMail mail,
            AdminEvents events, AlexProperties properties, Clock clock) {
        this.subscriptions = subscriptions;
        this.products = products;
        this.fulfillments = fulfillments;
        this.invoices = invoices;
        this.settings = settings;
        this.mail = mail;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
    }

    public boolean handles(PaymentEvent e) {
        return switch (e.kind()) {
            case TRIAL_STARTED, SUBSCRIPTION_ACTIVATED, RENEWED, CHANGED, PAST_DUE, CANCELED,
                    PAYMENT_ACTION_REQUIRED, CANCEL_SCHEDULED, CANCEL_REVOKED -> true;
            case PAYMENT_PROCESSING, CHECKOUT_COMPLETED -> e.subscriptionId() != null;
            default -> false;
        };
    }

    public Outcome onEvent(PaymentEvent e) {
        Subscription s = locate(e);
        Instant now = clock.instant();
        BillingProduct product = products.product(s.productId()).orElseThrow();
        return switch (e.kind()) {
            case TRIAL_STARTED -> trialStarted(s, product, e, now);
            case SUBSCRIPTION_ACTIVATED -> activated(s, product, e, now);
            case RENEWED -> renewed(s, product, e, now);
            case CHANGED -> changed(s, product, e, now);
            case PAST_DUE -> pastDue(s, product, now);
            case CANCELED -> {
                if (s.status() == Status.CANCELED) {
                    yield Outcome.ignored("already ended");
                }
                end(s, product, now);
                yield Outcome.PROCESSED;
            }
            case CANCEL_SCHEDULED, CANCEL_REVOKED -> {
                boolean scheduled = e.kind() == PaymentEvent.Kind.CANCEL_SCHEDULED;
                if (!s.status().live() || s.cancelAtPeriodEnd() == scheduled) {
                    yield Outcome.ignored("cancellation already " + (scheduled ? "scheduled" : "withdrawn"));
                }
                subscriptions.save(s.withCancelAtPeriodEnd(scheduled), now);
                Instant end = s.status() == Status.TRIALING && s.trialEnd() != null ? s.trialEnd() : s.currentPeriodEnd();
                mail.send(s.userId(), scheduled ? Template.BILLING_SUBSCRIPTION_CANCEL_SCHEDULED
                        : Template.BILLING_SUBSCRIPTION_CANCEL_REVOKED, "/compte/abonnement",
                        Map.of("product", product.displayName(), "date", end == null ? "" : DAY.format(end)), s.livemode());
                yield Outcome.PROCESSED;
            }
            case PAYMENT_ACTION_REQUIRED -> {
                if (!s.status().live()) {
                    yield Outcome.ignored("subscription not alive");
                }
                mail.send(s.userId(), Template.BILLING_PAYMENT_ACTION_REQUIRED, null,
                        Map.of("link", e.link() == null ? properties.publicUrl().resolve("/compte/abonnement").toString()
                                : e.link(), "product", product.displayName()), s.livemode());
                yield Outcome.PROCESSED;
            }
            case PAYMENT_PROCESSING, CHECKOUT_COMPLETED -> {
                if (!s.status().live()) {
                    yield Outcome.ignored("subscription not alive");
                }
                subscriptions.save(s.withProcessing(true), now);
                yield Outcome.PROCESSED;
            }
            default -> Outcome.ignored("not a subscription event");
        };
    }

    private Outcome trialStarted(Subscription s, BillingProduct product, PaymentEvent e, Instant now) {
        if (s.status() != Status.INCOMPLETE) {
            return Outcome.ignored("trial of a subscription in state " + s.status());
        }
        if (subscriptions.live(s.userId(), s.family()).filter(x -> !x.id().equals(s.id())).isPresent()) {
            events.emailAdmins(Template.BILLING_ADMIN_PAYMENT_ANOMALY, Map.of("target", "subscription " + s.id(),
                    "expected", "one subscription per family", "received", "a second one"), now);
            return Outcome.ignored("a second live subscription of the family");
        }
        Instant trialEnd = e.trialEnd();
        Subscription t = s.trialStarted(e.subscriptionId(), trialEnd, now);
        subscriptions.save(t, now);
        subscriptions.recordTrial(String.valueOf(s.buyerSnapshot().get("siren")), s.family(), s.userId(), s.id(), now,
                s.livemode());
        fulfillments.of(product).forEach(f -> f.onTrialStarted(fs(t, product)));
        mail.send(s.userId(), Template.BILLING_TRIAL_STARTED, "/compte/abonnement",
                Map.of("product", product.displayName(), "date", DAY.format(trialEnd)), s.livemode());
        return Outcome.PROCESSED;
    }

    private Outcome activated(Subscription s, BillingProduct product, PaymentEvent e, Instant now) {
        if (s.status() != Status.INCOMPLETE && s.status() != Status.TRIALING && s.status() != Status.PAST_DUE) {
            return Outcome.ignored("activation of a subscription in state " + s.status());
        }
        if (s.status() == Status.INCOMPLETE
                && subscriptions.live(s.userId(), s.family()).filter(x -> !x.id().equals(s.id())).isPresent()) {
            events.emailAdmins(Template.BILLING_ADMIN_PAYMENT_ANOMALY, Map.of("target", "subscription " + s.id(),
                    "expected", "one subscription per family", "received", "a second one"), now);
            return Outcome.ignored("a second live subscription of the family");
        }
        BillingPrice price = products.price(s.priceId()).orElseThrow();
        if (!amountMatches(price, e)) {
            return anomaly(s, price, e, now);
        }
        boolean conversion = s.trialEnd() != null;
        Subscription a = s.withPeriod(e.subscriptionId(), Status.ACTIVE, e.periodStart(), e.periodEnd());
        subscriptions.save(a, now);
        fulfillments.of(product).forEach(f -> f.onSubscriptionStarted(fs(a, product)));
        invoicePeriod(a, product, price, now);
        mail.send(s.userId(), conversion ? Template.BILLING_TRIAL_CONVERTED : Template.BILLING_SUBSCRIPTION_STARTED,
                "/compte/abonnement", Map.of("product", product.displayName(), "date", DAY.format(a.currentPeriodEnd())), s.livemode());
        return Outcome.PROCESSED;
    }

    private Outcome renewed(Subscription s, BillingProduct product, PaymentEvent e, Instant now) {
        if (s.status() == Status.TRIALING) {
            return activated(s, product, e, now); // the first payment after a trial is a period's renewal at Stripe
        }
        if (s.status() != Status.ACTIVE && s.status() != Status.PAST_DUE) {
            return Outcome.ignored("renewal of a subscription in state " + s.status());
        }
        if (s.currentPeriodEnd() != null && e.periodEnd() != null && !e.periodEnd().isAfter(s.currentPeriodEnd())) {
            return Outcome.ignored("period already counted");
        }
        Subscription current = s;
        BillingProduct currentProduct = product;
        // the provider's timestamps are in seconds: a second of tolerance
        if (s.pendingPriceId() != null && e.periodStart() != null
                && !e.periodStart().isBefore(s.pendingChangeAt().minusSeconds(1))) {
            BillingPrice pending = products.price(s.pendingPriceId()).orElseThrow();
            BillingProduct to = products.product(pending.productId()).orElseThrow();
            current = apply(s, product, to, pending.id(), now);
            currentProduct = to;
        }
        BillingPrice price = products.price(current.priceId()).orElseThrow();
        if (!amountMatches(price, e)) {
            return anomaly(s, price, e, now);
        }
        Subscription r = current.withPeriod(current.externalId(), Status.ACTIVE, e.periodStart(), e.periodEnd());
        subscriptions.save(r, now);
        BillingProduct p = currentProduct;
        fulfillments.of(p).forEach(f -> f.onSubscriptionRenewed(fs(r, p)));
        invoicePeriod(r, p, price, now);
        mail.send(s.userId(), Template.BILLING_SUBSCRIPTION_RENEWED, "/compte/factures",
                Map.of("product", p.displayName(), "date", DAY.format(r.currentPeriodEnd())), s.livemode());
        return Outcome.PROCESSED;
    }

    /** An upgrade confirmed by the provider, with its prorated amount (checked against our prices). */
    private Outcome changed(Subscription s, BillingProduct from, PaymentEvent e, Instant now) {
        if (!s.status().live()) {
            return Outcome.ignored("change of a subscription in state " + s.status());
        }
        UUID priceId = parse(e.priceId());
        if (priceId == null || priceId.equals(s.priceId())) {
            return Outcome.ignored("change already applied");
        }
        BillingPrice to = products.price(priceId).orElseThrow(() -> new Outcome.UnknownTarget("price " + e.priceId()));
        BillingPrice old = products.price(s.priceId()).orElseThrow();
        BillingProduct toProduct = products.product(to.productId()).orElseThrow();
        Subscription changed = apply(s, from, toProduct, to.id(), now);
        subscriptions.save(changed, now);
        long charged = e.amountCents() == null ? 0 : e.amountCents();
        int max = Math.max(0, (to.amountHtCents() + to.vatCents()) - (old.amountHtCents() + old.vatCents()));
        if (charged > max || !"EUR".equalsIgnoreCase(e.currency())) {
            events.emailAdmins(Template.BILLING_ADMIN_PAYMENT_ANOMALY, Map.of("target", "subscription " + s.id(),
                    "expected", "≤ " + euros(max), "received", euros(charged)), now);
        }
        if (charged > 0 && s.status() != Status.TRIALING) {
            int ht = htOf((int) charged, to.vatRateBp());
            invoices.issue(new InvoiceService.Request(s.userId(), null, s.id(), s.buyerSnapshot(),
                    List.of(new FacturX.Line(toProduct.displayName() + " — régularisation au prorata jusqu'au "
                            + DAY.format(s.currentPeriodEnd().minusSeconds(1)), 1, ht, to.vatRateBp())),
                    now, now, s.currentPeriodEnd(), s.livemode()));
        }
        return Outcome.PROCESSED;
    }

    private Outcome pastDue(Subscription s, BillingProduct product, Instant now) {
        if (s.status() == Status.PAST_DUE) {
            mail.send(s.userId(), Template.BILLING_PAYMENT_FAILED, "/compte/abonnement",
                    Map.of("product", product.displayName()), s.livemode());
            return Outcome.PROCESSED;
        }
        if (s.status() != Status.ACTIVE && s.status() != Status.TRIALING) {
            return Outcome.ignored("past due in state " + s.status());
        }
        Instant grace = now.plus(settings.duration(BillingSettings.GRACE));
        Subscription p = s.pastDue(grace);
        subscriptions.save(p, now);
        mail.send(s.userId(), Template.BILLING_SUBSCRIPTION_PAST_DUE, "/compte/abonnement",
                Map.of("product", product.displayName(), "date", DAY.format(grace)), s.livemode());
        return Outcome.PROCESSED;
    }

    /** The end: rights go (onSubscriptionEnded), the row stays for the accounts. */
    void end(Subscription s, BillingProduct product, Instant now) {
        Status before = s.status();
        Subscription c = s.canceled();
        subscriptions.save(c, now);
        if (before.live() && s.userId() != null) {
            fulfillments.of(product).forEach(f -> f.onSubscriptionEnded(fs(c, product)));
            mail.send(s.userId(), Template.BILLING_SUBSCRIPTION_ENDED, "/compte/abonnement",
                    Map.of("product", product.displayName()), s.livemode());
        }
    }
    /** The product changes (fulfillments on the union of both), the period stays. */
    Subscription apply(Subscription s, BillingProduct from, BillingProduct to, UUID priceId, Instant now) {
        Subscription c = s.changedTo(to.id(), priceId);
        subscriptions.save(c, now);
        fulfillments.union(from, to).forEach(f -> f.onSubscriptionChanged(fs(c, to), from, to));
        return c;
    }

    private void invoicePeriod(Subscription s, BillingProduct product, BillingPrice price, Instant now) {
        String label = product.displayName() + " — " + MONTH.format(s.currentPeriodStart());
        invoices.issue(new InvoiceService.Request(s.userId(), null, s.id(), s.buyerSnapshot(),
                List.of(new FacturX.Line(label, 1, price.amountHtCents(), price.vatRateBp())), now,
                s.currentPeriodStart(), s.currentPeriodEnd(), s.livemode()));
    }

    private Outcome anomaly(Subscription s, BillingPrice price, PaymentEvent e, Instant now) {
        events.emailAdmins(Template.BILLING_ADMIN_PAYMENT_ANOMALY, Map.of("target", "subscription " + s.id(),
                "expected", euros(price.amountHtCents() + price.vatCents()),
                "received", e.amountCents() == null ? "?" : euros(e.amountCents()) + " " + e.currency()), now);
        return Outcome.ignored("amount or currency differs from the price");
    }

    private static boolean amountMatches(BillingPrice price, PaymentEvent e) {
        return e.amountCents() != null && e.amountCents() == price.amountHtCents() + price.vatCents()
                && "EUR".equalsIgnoreCase(e.currency());
    }

    static Fulfillment.Subscription fs(Subscription s, BillingProduct product) {
        return new Fulfillment.Subscription(s.id(), s.userId(), product, s.priceId(), s.currentPeriodStart(),
                s.currentPeriodEnd(), s.trialEnd());
    }

    private Subscription locate(PaymentEvent e) {
        if (e.subscriptionId() != null) {
            var found = subscriptions.lockByExternal(e.subscriptionId());
            if (found.isPresent()) {
                return found.get();
            }
        }
        if (e.checkoutId() != null) {
            return subscriptions.lockByCheckout(e.checkoutId())
                    .orElseThrow(() -> new Outcome.UnknownTarget("checkout " + e.checkoutId()));
        }
        // our row's id in the provider's metadata (Stripe: subscription_row)
        UUID row = parse(e.orderId());
        if (row != null) {
            return subscriptions.lock(row).orElseThrow(() -> new Outcome.UnknownTarget("subscription row " + row));
        }
        throw new Outcome.UnknownTarget("subscription " + e.subscriptionId());
    }
    private static UUID parse(String id) {
        try {
            return id == null ? null : UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String euros(long cents) {
        return String.format(Locale.FRANCE, "%.2f €", cents / 100.0);
    }

    /** The amount excluding VAT whose VAT (half up to the cent) gives back `ttc` exactly, when one exists. (pure, tested) */
    static int htOf(int ttc, int rateBp) {
        int guess = (int) Math.round(ttc * 10_000.0 / (10_000 + rateBp));
        for (int d : new int[] {0, -1, 1, -2, 2}) {
            int ht = guess + d;
            if (ht + (int) ((ht * (long) rateBp + 5_000) / 10_000) == ttc) {
                return ht;
            }
        }
        return guess;
    }
}
