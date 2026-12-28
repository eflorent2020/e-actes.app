package fr.alex_app.api.billing.subscription;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.AccountService.AccountDeleting;
import fr.alex_app.api.billing.BillingMail;
import fr.alex_app.api.billing.BillingProperties;
import fr.alex_app.api.billing.BillingSettings;
import fr.alex_app.api.billing.catalog.BillingPrice;
import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.catalog.ProductRepository;
import fr.alex_app.api.billing.fulfillment.Fulfillment;
import fr.alex_app.api.billing.fulfillment.FulfillmentRegistry;
import fr.alex_app.api.billing.invoicing.FacturX;
import fr.alex_app.api.billing.invoicing.InvoiceService;
import fr.alex_app.api.billing.payments.CustomerSync;
import fr.alex_app.api.billing.payments.Outcome;
import fr.alex_app.api.billing.payments.PaymentEvent;
import fr.alex_app.api.billing.payments.PaymentProvider;
import fr.alex_app.api.billing.payments.Payments;
import fr.alex_app.api.billing.subscription.SubscriptionRepository.Status;
import fr.alex_app.api.billing.subscription.SubscriptionRepository.Subscription;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * Subscriptions (CONCEPTION-facturation.md §F6): one alive per account and family; the trial with the payment
 * method collected first, one per SIREN and family (§F6.1); upgrades now with the provider's proration, downgrades
 * at the end of the period (§F6.2); grace, strong authentication and SEPA debits (§F6.3). The state changes on the
 * provider's verified events only, in their transaction.
 */
@Service
public class SubscriptionService {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(PARIS);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE).withZone(PARIS);

    public record Started(UUID id, String url) {
    }

    public record ChangeRequest(UUID priceId) {
    }

    public record Change(String effective, Instant at) {
    }

    public record CancelRequest(Boolean atPeriodEnd) {
    }

    public record ExtendTrialRequest(Integer days) {
    }

    public record MigrateRequest(UUID toPriceId) {
    }

    /** What the account sees of a subscription: no provider identifier, no buyer copy. */
    public record View(UUID id, String product, String productCode, String family, int tier, UUID priceId,
            int amountHtCents, int amountTtcCents, String interval, String status, Instant trialEnd,
            Instant currentPeriodStart, Instant currentPeriodEnd, boolean cancelAtPeriodEnd, String pendingProduct,
            UUID pendingPriceId, Instant pendingChangeAt, boolean paymentProcessing, Instant graceUntil) {
    }

    private final SubscriptionRepository subscriptions;
    private final ProductRepository products;
    private final FulfillmentRegistry fulfillments;
    private final InvoiceService invoices;
    private final Payments payments;
    private final CustomerSync customers;
    private final AppSettings settings;
    private final BillingMail mail;
    private final AdminEvents events;
    private final AlexProperties properties;
    private final Clock clock;

    public SubscriptionService(SubscriptionRepository subscriptions, ProductRepository products,
            FulfillmentRegistry fulfillments, InvoiceService invoices, Payments payments, CustomerSync customers,
            AppSettings settings, BillingMail mail, AdminEvents events, AlexProperties properties, Clock clock) {
        this.subscriptions = subscriptions;
        this.products = products;
        this.fulfillments = fulfillments;
        this.invoices = invoices;
        this.payments = payments;
        this.customers = customers;
        this.settings = settings;
        this.mail = mail;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ checkout (called by CheckoutService)

    public Started checkout(PaymentProvider provider, String customer, UUID userId, BillingProduct product,
            BillingPrice price, boolean trial, Map<String, Object> buyer) {
        if (price.billingInterval() == BillingPrice.Interval.NONE) {
            throw ApiException.validation("priceId", "NOT_RECURRING", "This price is not a subscription's.");
        }
        if (subscriptions.live(userId, product.family()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_SUBSCRIBED",
                    "An offer of this family is already subscribed: change the offer instead.");
        }
        int trialDays = 0;
        if (trial) {
            if (price.trialDays() <= 0) {
                throw ApiException.validation("trial", "NO_TRIAL", "This offer has no trial.");
            }
            if (subscriptions.trialUsed(String.valueOf(buyer.get("siren")), product.family(), provider.live())) {
                throw new ApiException(HttpStatus.CONFLICT, "TRIAL_ALREADY_USED",
                        "This firm already had its trial: the offer can be subscribed without one.");
            }
            trialDays = price.trialDays();
        }
        Instant now = clock.instant();
        UUID id = subscriptions.insert(userId, product.id(), price.id(), product.family(), provider.code(), buyer, now);
        String site = properties.publicUrl().toString().replaceAll("/+$", "");
        PaymentProvider.Checkout c = provider.createSubscriptionCheckout(id.toString(), userId.toString(), customer,
                price.id().toString(), price.ref(provider.live()), price.amountHtCents() + price.vatCents(), trialDays,
                price.trialRequiresPaymentMethod(), site + "/compte/abonnement?abonnement=" + id,
                site + "/compte/abonnement?annule=1");
        subscriptions.checkoutOpened(id, c.checkoutId());
        return new Started(id, c.url());
    }

    // ------------------------------------------------------------------ the account

    @Transactional(readOnly = true)
    public List<View> forUser(UUID userId) {
        return subscriptions.forUser(userId).stream().map(this::view).toList();
    }

    public View view(Subscription s) {
        BillingProduct p = products.product(s.productId()).orElseThrow();
        BillingPrice price = products.price(s.priceId()).orElseThrow();
        String pending = s.pendingPriceId() == null ? null : products.price(s.pendingPriceId())
                .flatMap(x -> products.product(x.productId())).map(BillingProduct::displayName).orElse(null);
        return new View(s.id(), p.displayName(), p.code(), p.family(), p.tier(), price.id(), price.amountHtCents(),
                price.amountHtCents() + price.vatCents(), price.billingInterval().name(), s.status().name(), s.trialEnd(),
                s.currentPeriodStart(), s.currentPeriodEnd(), s.cancelAtPeriodEnd(), pending, s.pendingPriceId(),
                s.pendingChangeAt(), s.paymentProcessing(), s.graceUntil());
    }

    /** Upgrade now (prorated by the provider, applied at its confirmation), downgrade at the period's end. */
    @Transactional
    public Change change(UUID userId, List<String> roles, UUID subscriptionId, ChangeRequest r) {
        Subscription s = owned(userId, subscriptionId);
        if (!s.status().live() || s.status() == Status.PAST_DUE) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_CHANGEABLE", "This subscription cannot change offer now.");
        }
        if (r == null || r.priceId() == null) {
            throw ApiException.validation("priceId", "REQUIRED", "A price.");
        }
        BillingPrice to = products.price(r.priceId()).filter(BillingPrice::active)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such price on sale."));
        BillingProduct toProduct = products.product(to.productId()).filter(p -> p.active() && p.purchasable())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such product on sale."));
        BillingProduct fromProduct = products.product(s.productId()).orElseThrow();
        if (!toProduct.family().equals(s.family()) || to.billingInterval() == BillingPrice.Interval.NONE) {
            throw ApiException.validation("priceId", "OTHER_FAMILY", "An offer of the same family.");
        }
        if (to.id().equals(s.priceId())) {
            throw ApiException.validation("priceId", "SAME_PRICE", "This is the current offer.");
        }
        if (!toProduct.eligibleRoles().isEmpty() && toProduct.eligibleRoles().stream().noneMatch(roles::contains)
                && !fromProduct.grantsRoles().stream().anyMatch(toProduct.eligibleRoles()::contains)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ELIGIBLE", "This offer is not open to this account.");
        }
        PaymentProvider provider = provider(s);
        Instant now = clock.instant();
        int toTtc = to.amountHtCents() + to.vatCents();
        if (s.status() == Status.TRIALING) {
            // during the trial: immediate, without proration, the trial goes on until its date
            Subscription changed = apply(s, fromProduct, toProduct, to.id(), now);
            subscriptions.save(changed, now);
            provider.changeSubscription(s.externalId(), to.id().toString(), to.ref(provider.live()), toTtc, false);
            return new Change("NOW", now);
        }
        if (toProduct.tier() > fromProduct.tier()) {
            if (s.pendingPriceId() != null) {
                provider.scheduleChange(s.externalId(), null, null, 0, null);
                subscriptions.save(with(s, null, null), now);
            }
            provider.changeSubscription(s.externalId(), to.id().toString(), to.ref(provider.live()), toTtc, true);
            return new Change("NOW", now);
        }
        Instant at = s.currentPeriodEnd();
        provider.scheduleChange(s.externalId(), to.id().toString(), to.ref(provider.live()), toTtc, at);
        subscriptions.save(with(s, to.id(), at), now);
        mail.send(userId, Template.BILLING_PLAN_CHANGE_SCHEDULED, "/compte/abonnement",
                Map.of("product", toProduct.displayName(), "date", DAY.format(at)), s.provider());
        return new Change("PERIOD_END", at);
    }

    @Transactional
    public View cancelPendingChange(UUID userId, UUID subscriptionId) {
        Subscription s = owned(userId, subscriptionId);
        if (s.pendingPriceId() == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NO_PENDING_CHANGE", "No change is scheduled.");
        }
        provider(s).scheduleChange(s.externalId(), null, null, 0, null);
        Instant now = clock.instant();
        subscriptions.save(with(s, null, null), now);
        return view(subscriptions.find(s.id()).orElseThrow());
    }

    @Transactional
    public String portal(UUID userId, List<String> roles) {
        PaymentProvider provider = payments.provider(roles);
        String customer = customers.ensure(provider, userId);
        return provider.portalUrl(customer, properties.publicUrl().resolve("/compte/abonnement").toString());
    }

    // ------------------------------------------------------------------ events (inside the event's transaction)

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
                subscriptions.save(cancelling(s, scheduled), now);
                Instant end = s.status() == Status.TRIALING && s.trialEnd() != null ? s.trialEnd() : s.currentPeriodEnd();
                mail.send(s.userId(), scheduled ? Template.BILLING_SUBSCRIPTION_CANCEL_SCHEDULED
                        : Template.BILLING_SUBSCRIPTION_CANCEL_REVOKED, "/compte/abonnement",
                        Map.of("product", product.displayName(), "date", end == null ? "" : DAY.format(end)), s.provider());
                yield Outcome.PROCESSED;
            }
            case PAYMENT_ACTION_REQUIRED -> {
                if (!s.status().live()) {
                    yield Outcome.ignored("subscription not alive");
                }
                mail.send(s.userId(), Template.BILLING_PAYMENT_ACTION_REQUIRED, null,
                        Map.of("link", e.link() == null ? properties.publicUrl().resolve("/compte/abonnement").toString()
                                : e.link(), "product", product.displayName()), s.provider());
                yield Outcome.PROCESSED;
            }
            case PAYMENT_PROCESSING, CHECKOUT_COMPLETED -> {
                if (!s.status().live()) {
                    yield Outcome.ignored("subscription not alive");
                }
                subscriptions.save(processing(s, true), now);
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
        Subscription t = new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                s.externalCheckoutId(), e.subscriptionId(), Status.TRIALING, trialEnd, null, now, trialEnd, false, null,
                null, false, null, s.buyerSnapshot(), s.createdAt());
        subscriptions.save(t, now);
        subscriptions.recordTrial(String.valueOf(s.buyerSnapshot().get("siren")), s.family(), s.userId(), s.id(), now,
                !BillingProperties.testCode(s.provider()));
        fulfillments.of(product).forEach(f -> f.onTrialStarted(fs(t, product)));
        mail.send(s.userId(), Template.BILLING_TRIAL_STARTED, "/compte/abonnement",
                Map.of("product", product.displayName(), "date", DAY.format(trialEnd)), s.provider());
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
        Subscription a = period(s, e.subscriptionId(), Status.ACTIVE, e.periodStart(), e.periodEnd());
        subscriptions.save(a, now);
        fulfillments.of(product).forEach(f -> f.onSubscriptionStarted(fs(a, product)));
        invoicePeriod(a, product, price, now);
        mail.send(s.userId(), conversion ? Template.BILLING_TRIAL_CONVERTED : Template.BILLING_SUBSCRIPTION_STARTED,
                "/compte/abonnement", Map.of("product", product.displayName(), "date", DAY.format(a.currentPeriodEnd())), s.provider());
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
        Subscription r = period(current, current.externalId(), Status.ACTIVE, e.periodStart(), e.periodEnd());
        subscriptions.save(r, now);
        BillingProduct p = currentProduct;
        fulfillments.of(p).forEach(f -> f.onSubscriptionRenewed(fs(r, p)));
        invoicePeriod(r, p, price, now);
        mail.send(s.userId(), Template.BILLING_SUBSCRIPTION_RENEWED, "/compte/factures",
                Map.of("product", p.displayName(), "date", DAY.format(r.currentPeriodEnd())), s.provider());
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
                    now, now, s.currentPeriodEnd(), !BillingProperties.testCode(s.provider())));
        }
        return Outcome.PROCESSED;
    }

    private Outcome pastDue(Subscription s, BillingProduct product, Instant now) {
        if (s.status() == Status.PAST_DUE) {
            mail.send(s.userId(), Template.BILLING_PAYMENT_FAILED, "/compte/abonnement",
                    Map.of("product", product.displayName()), s.provider());
            return Outcome.PROCESSED;
        }
        if (s.status() != Status.ACTIVE && s.status() != Status.TRIALING) {
            return Outcome.ignored("past due in state " + s.status());
        }
        Instant grace = now.plus(settings.duration(BillingSettings.GRACE));
        Subscription p = new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                s.externalCheckoutId(), s.externalId(), Status.PAST_DUE, s.trialEnd(), s.trialRemindedAt(),
                s.currentPeriodStart(), s.currentPeriodEnd(), s.cancelAtPeriodEnd(), s.pendingPriceId(),
                s.pendingChangeAt(), false, grace, s.buyerSnapshot(), s.createdAt());
        subscriptions.save(p, now);
        mail.send(s.userId(), Template.BILLING_SUBSCRIPTION_PAST_DUE, "/compte/abonnement",
                Map.of("product", product.displayName(), "date", DAY.format(grace)), s.provider());
        return Outcome.PROCESSED;
    }

    /** The end: rights go (onSubscriptionEnded), the row stays for the accounts. */
    private void end(Subscription s, BillingProduct product, Instant now) {
        Status before = s.status();
        Subscription c = new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                s.externalCheckoutId(), s.externalId(), Status.CANCELED, s.trialEnd(), s.trialRemindedAt(),
                s.currentPeriodStart(), s.currentPeriodEnd(), s.cancelAtPeriodEnd(), null, null, false, null,
                s.buyerSnapshot(), s.createdAt());
        subscriptions.save(c, now);
        if (before.live() && s.userId() != null) {
            fulfillments.of(product).forEach(f -> f.onSubscriptionEnded(fs(c, product)));
            mail.send(s.userId(), Template.BILLING_SUBSCRIPTION_ENDED, "/compte/abonnement",
                    Map.of("product", product.displayName()), s.provider());
        }
    }

    // ------------------------------------------------------------------ admin

    @Transactional
    public View adminCancel(UUID admin, UUID id, CancelRequest r) {
        Subscription s = subscriptions.lock(id).filter(x -> x.status().live())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No live subscription."));
        boolean atEnd = r == null || r.atPeriodEnd() == null || r.atPeriodEnd();
        Instant now = clock.instant();
        provider(s).cancelSubscription(s.externalId(), atEnd);
        if (atEnd) {
            subscriptions.save(new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                    s.externalCheckoutId(), s.externalId(), s.status(), s.trialEnd(), s.trialRemindedAt(),
                    s.currentPeriodStart(), s.currentPeriodEnd(), true, s.pendingPriceId(), s.pendingChangeAt(),
                    s.paymentProcessing(), s.graceUntil(), s.buyerSnapshot(), s.createdAt()), now);
        }
        events.record(admin, "subscription:" + id, "SUBSCRIPTION_CANCELED", Map.of("atPeriodEnd", atEnd), now);
        return view(subscriptions.find(id).orElseThrow());
    }

    @Transactional
    public View extendTrial(UUID admin, UUID id, ExtendTrialRequest r) {
        Subscription s = subscriptions.lock(id).filter(x -> x.status() == Status.TRIALING)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No subscription in trial."));
        if (r == null || r.days() == null || r.days() < 1 || r.days() > 90) {
            throw ApiException.validation("days", "OUT_OF_BOUNDS", "Between 1 and 90 days.");
        }
        Instant now = clock.instant();
        Instant end = s.trialEnd().plus(Duration.ofDays(r.days()));
        provider(s).extendTrial(s.externalId(), end);
        subscriptions.save(new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                s.externalCheckoutId(), s.externalId(), s.status(), end, null, s.currentPeriodStart(), end,
                s.cancelAtPeriodEnd(), s.pendingPriceId(), s.pendingChangeAt(), s.paymentProcessing(), s.graceUntil(),
                s.buyerSnapshot(), s.createdAt()), now);
        events.record(admin, "subscription:" + id, "TRIAL_EXTENDED", Map.of("days", r.days(), "trialEnd", end.toString()), now);
        return view(subscriptions.find(id).orElseThrow());
    }

    /** Subscribers of a product move to its new price at their next period, after an email. */
    @Transactional
    public Map<String, Object> migrate(UUID admin, UUID productId, MigrateRequest r) {
        BillingPrice to = products.price(r == null ? null : r.toPriceId()).filter(BillingPrice::active)
                .filter(p -> p.productId().equals(productId))
                .orElseThrow(() -> ApiException.validation("toPriceId", "INVALID", "An active price of this product."));
        BillingProduct product = products.product(productId).orElseThrow();
        Instant now = clock.instant();
        int moved = 0;
        for (Subscription s : subscriptions.liveOfProduct(productId)) {
            if (s.priceId().equals(to.id()) || s.externalId() == null) {
                continue;
            }
            Instant at = s.currentPeriodEnd() != null ? s.currentPeriodEnd() : s.trialEnd();
            PaymentProvider channel = provider(s);
            channel.scheduleChange(s.externalId(), to.id().toString(), to.ref(channel.live()),
                    to.amountHtCents() + to.vatCents(), at);
            subscriptions.save(with(subscriptions.lock(s.id()).orElseThrow(), to.id(), at), now);
            mail.send(s.userId(), Template.BILLING_SUBSCRIPTION_PRICE_CHANGE, "/compte/abonnement",
                    Map.of("product", product.displayName(), "date", DAY.format(at),
                            "amount", euros(to.amountHtCents() + to.vatCents())), s.provider());
            moved++;
        }
        events.record(admin, "product:" + productId, "SUBSCRIBERS_MIGRATED", Map.of("toPriceId", to.id().toString(),
                "subscriptions", moved), now);
        return Map.of("subscriptions", moved);
    }

    // ------------------------------------------------------------------ jobs

    /** BILLING_TRIAL_ENDING at D − `billing.trial.reminder-days` (the provider only warns 3 days before). */
    @Scheduled(cron = "0 0 9 * * *", zone = "Europe/Paris")
    @Transactional
    public void remindTrials() {
        Instant now = clock.instant();
        long days = settings.number(BillingSettings.TRIAL_REMINDER_DAYS);
        for (Subscription s : subscriptions.trialsEndingBefore(now.plus(Duration.ofDays(days)))) {
            BillingProduct p = products.product(s.productId()).orElseThrow();
            mail.send(s.userId(), Template.BILLING_TRIAL_ENDING, "/compte/abonnement",
                    Map.of("product", p.displayName(), "date", DAY.format(s.trialEnd())), s.provider());
            subscriptions.save(new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                    s.externalCheckoutId(), s.externalId(), s.status(), s.trialEnd(), now, s.currentPeriodStart(),
                    s.currentPeriodEnd(), s.cancelAtPeriodEnd(), s.pendingPriceId(), s.pendingChangeAt(),
                    s.paymentProcessing(), s.graceUntil(), s.buyerSnapshot(), s.createdAt()), now);
        }
    }

    /** Past the grace: the subscription ends here and at the provider. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT3M")
    @Transactional
    public void endGraceOver() {
        Instant now = clock.instant();
        for (Subscription s : subscriptions.graceOver(now)) {
            Subscription locked = subscriptions.lock(s.id()).orElseThrow();
            if (locked.status() != Status.PAST_DUE) {
                continue;
            }
            payments.byCode(s.provider()).ifPresent(p -> p.cancelSubscription(s.externalId(), false));
            end(locked, products.product(s.productId()).orElseThrow(), now);
        }
    }

    /** Purge of the test data: the test channel's running subscriptions end now, here and at the provider. */
    @Transactional
    public int endTestSubscriptions() {
        Instant now = clock.instant();
        int n = 0;
        for (Subscription s : subscriptions.liveTest()) {
            Subscription locked = subscriptions.lock(s.id()).orElseThrow();
            if (s.externalId() != null) {
                try {
                    payments.byCode(s.provider()).ifPresent(p -> p.cancelSubscription(s.externalId(), false));
                } catch (RuntimeException e) {
                    // already gone at the provider: it ends here all the same
                }
            }
            end(locked, products.product(s.productId()).orElseThrow(), now);
            n++;
        }
        return n;
    }

    /** Account deletion: every live subscription ends now at the provider; the rows stay, anonymised (SET NULL). */
    @EventListener
    public void onAccountDeleting(AccountDeleting e) {
        Instant now = clock.instant();
        for (Subscription s : subscriptions.liveOfUser(e.userId())) {
            if (s.externalId() != null) {
                payments.byCode(s.provider()).ifPresent(p -> p.cancelSubscription(s.externalId(), false));
            }
            subscriptions.save(new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                    s.externalCheckoutId(), s.externalId(), Status.CANCELED, s.trialEnd(), s.trialRemindedAt(),
                    s.currentPeriodStart(), s.currentPeriodEnd(), s.cancelAtPeriodEnd(), null, null, false, null,
                    s.buyerSnapshot(), s.createdAt()), now);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** The product changes (fulfillments on the union of both), the period stays. */
    private Subscription apply(Subscription s, BillingProduct from, BillingProduct to, UUID priceId, Instant now) {
        Subscription c = new Subscription(s.id(), s.userId(), to.id(), priceId, s.family(), s.provider(),
                s.externalCheckoutId(), s.externalId(), s.status(), s.trialEnd(), s.trialRemindedAt(),
                s.currentPeriodStart(), s.currentPeriodEnd(), s.cancelAtPeriodEnd(), null, null, s.paymentProcessing(),
                s.graceUntil(), s.buyerSnapshot(), s.createdAt());
        subscriptions.save(c, now);
        fulfillments.union(from, to).forEach(f -> f.onSubscriptionChanged(fs(c, to), from, to));
        return c;
    }

    private void invoicePeriod(Subscription s, BillingProduct product, BillingPrice price, Instant now) {
        String label = product.displayName() + " — " + MONTH.format(s.currentPeriodStart());
        invoices.issue(new InvoiceService.Request(s.userId(), null, s.id(), s.buyerSnapshot(),
                List.of(new FacturX.Line(label, 1, price.amountHtCents(), price.vatRateBp())), now,
                s.currentPeriodStart(), s.currentPeriodEnd(), !BillingProperties.testCode(s.provider())));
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

    private static Subscription period(Subscription s, String externalId, Status status, Instant start, Instant end) {
        return new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                s.externalCheckoutId(), externalId, status, s.trialEnd(), s.trialRemindedAt(), start, end,
                s.cancelAtPeriodEnd(), s.pendingPriceId(), s.pendingChangeAt(), false, null, s.buyerSnapshot(),
                s.createdAt());
    }

    private static Subscription with(Subscription s, UUID pendingPrice, Instant at) {
        return new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                s.externalCheckoutId(), s.externalId(), s.status(), s.trialEnd(), s.trialRemindedAt(),
                s.currentPeriodStart(), s.currentPeriodEnd(), s.cancelAtPeriodEnd(), pendingPrice, at,
                s.paymentProcessing(), s.graceUntil(), s.buyerSnapshot(), s.createdAt());
    }

    private static Subscription cancelling(Subscription s, boolean atPeriodEnd) {
        return new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                s.externalCheckoutId(), s.externalId(), s.status(), s.trialEnd(), s.trialRemindedAt(),
                s.currentPeriodStart(), s.currentPeriodEnd(), atPeriodEnd, s.pendingPriceId(), s.pendingChangeAt(),
                s.paymentProcessing(), s.graceUntil(), s.buyerSnapshot(), s.createdAt());
    }

    private static Subscription processing(Subscription s, boolean processing) {
        return new Subscription(s.id(), s.userId(), s.productId(), s.priceId(), s.family(), s.provider(),
                s.externalCheckoutId(), s.externalId(), s.status(), s.trialEnd(), s.trialRemindedAt(),
                s.currentPeriodStart(), s.currentPeriodEnd(), s.cancelAtPeriodEnd(), s.pendingPriceId(),
                s.pendingChangeAt(), processing, s.graceUntil(), s.buyerSnapshot(), s.createdAt());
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

    private Subscription owned(UUID userId, UUID id) {
        return subscriptions.lock(id).filter(s -> userId.equals(s.userId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such subscription."));
    }

    private PaymentProvider provider(Subscription s) {
        if (s.externalId() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_CHANGEABLE", "This subscription is not started yet.");
        }
        return payments.byCode(s.provider()).orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "BILLING_DISABLED", "The subscription's payment provider is not configured."));
    }

    private static UUID parse(String id) {
        try {
            return id == null ? null : UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String euros(long cents) {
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
