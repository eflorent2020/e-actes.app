package fr.alex_app.api.billing.subscription;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.AccountService.AccountDeleting;
import fr.alex_app.api.billing.BillingMail;
import fr.alex_app.api.billing.BillingSettings;
import fr.alex_app.api.billing.catalog.BillingPrice;
import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.catalog.ProductRepository;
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
 * provider's verified events only, in their transaction (SubscriptionEvents).
 */
@Service
public class SubscriptionService {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(PARIS);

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
    private final SubscriptionEvents lifecycle;
    private final ProductRepository products;
    private final Payments payments;
    private final CustomerSync customers;
    private final AppSettings settings;
    private final BillingMail mail;
    private final AdminEvents events;
    private final AlexProperties properties;
    private final Clock clock;

    public SubscriptionService(SubscriptionRepository subscriptions, SubscriptionEvents lifecycle, ProductRepository products,
            Payments payments, CustomerSync customers,
            AppSettings settings, BillingMail mail, AdminEvents events, AlexProperties properties, Clock clock) {
        this.subscriptions = subscriptions;
        this.lifecycle = lifecycle;
        this.products = products;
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
            Subscription changed = lifecycle.apply(s, fromProduct, toProduct, to.id(), now);
            subscriptions.save(changed, now);
            provider.changeSubscription(s.externalId(), to.id().toString(), to.ref(provider.live()), toTtc, false);
            return new Change("NOW", now);
        }
        if (toProduct.tier() > fromProduct.tier()) {
            if (s.pendingPriceId() != null) {
                provider.scheduleChange(s.externalId(), null, null, 0, null);
                subscriptions.save(s.withPending(null, null), now);
            }
            provider.changeSubscription(s.externalId(), to.id().toString(), to.ref(provider.live()), toTtc, true);
            return new Change("NOW", now);
        }
        Instant at = s.currentPeriodEnd();
        provider.scheduleChange(s.externalId(), to.id().toString(), to.ref(provider.live()), toTtc, at);
        subscriptions.save(s.withPending(to.id(), at), now);
        mail.send(userId, Template.BILLING_PLAN_CHANGE_SCHEDULED, "/compte/abonnement",
                Map.of("product", toProduct.displayName(), "date", DAY.format(at)), s.livemode());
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
        subscriptions.save(s.withPending(null, null), now);
        return view(subscriptions.find(s.id()).orElseThrow());
    }

    @Transactional
    public String portal(UUID userId, List<String> roles) {
        // the channel of the running subscription (a client made tester keeps managing a real one), else the account's
        PaymentProvider provider = subscriptions.liveOfUser(userId).stream().filter(s -> s.externalId() != null)
                .findFirst().flatMap(s -> payments.byCode(s.provider())).orElseGet(() -> payments.provider(roles));
        String customer = customers.ensure(provider, userId);
        return provider.portalUrl(customer, properties.publicUrl().resolve("/compte/abonnement").toString());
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
            subscriptions.save(s.withCancelAtPeriodEnd(true), now);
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
        subscriptions.save(s.withTrialEnd(end), now);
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
            subscriptions.save(subscriptions.lock(s.id()).orElseThrow().withPending(to.id(), at), now);
            mail.send(s.userId(), Template.BILLING_SUBSCRIPTION_PRICE_CHANGE, "/compte/abonnement",
                    Map.of("product", product.displayName(), "date", DAY.format(at),
                            "amount", SubscriptionEvents.euros(to.amountHtCents() + to.vatCents())), s.livemode());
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
                    Map.of("product", p.displayName(), "date", DAY.format(s.trialEnd())), s.livemode());
            subscriptions.save(s.withTrialReminded(now), now);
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
            lifecycle.end(locked, products.product(s.productId()).orElseThrow(), now);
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
            lifecycle.end(locked, products.product(s.productId()).orElseThrow(), now);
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
            subscriptions.save(s.canceled(), now);
        }
    }

    // ------------------------------------------------------------------ helpers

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

}
