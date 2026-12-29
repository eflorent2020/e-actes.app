package fr.alex_app.api.billing.catalog;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.billing.fulfillment.FulfillmentRegistry;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;

/** The catalogue (CONCEPTION-facturation.md §F2, §F13): admins write it, the site reads it. */
@Service
public class CatalogService {

    private static final Pattern CODE = Pattern.compile("^[a-z0-9][a-z0-9-]{1,63}$");
    private static final Pattern FAMILY = Pattern.compile("^[A-Z][A-Z0-9_]{1,31}$");
    private static final Set<String> ROLES = Set.of("USER", "ADMIN", "CUSTOMER", "FREEBIE", "BACKUP_BETA", "LLM_ROUTER",
            "BILLING_TESTER");

    public record ProductRequest(String code, String displayName, String description, List<String> features,
            BillingProduct.Kind kind,
            String family, Integer tier, List<String> fulfillments, List<String> grantsRoles,
            Map<String, Object> config, List<String> eligibleRoles, Boolean purchasable, Boolean active,
            Integer sortOrder) {
    }

    public record PriceRequest(Integer amountHtCents, Integer vatRateBp, BillingPrice.Interval billingInterval,
            String externalPriceRef, String externalPriceRefTest, Integer trialDays, Boolean trialRequiresPaymentMethod,
            Boolean active) {
    }

    /** What the sales page shows: no internal field (no config, no reference at the payment provider). */
    public record PublicPrice(UUID id, int amountHtCents, int vatCents, int amountTtcCents, String currency,
            String billingInterval, int trialDays) {
    }

    public record PublicProduct(String code, String displayName, String description, List<String> features,
            String kind, String family, int tier, List<PublicPrice> prices) {
    }

    public record AccountProduct(PublicProduct product, boolean eligible, String reason) {
    }

    public record AdminProduct(BillingProduct product, List<BillingPrice> prices) {
    }

    private final ProductRepository products;
    private final CatalogSync sync;
    private final FulfillmentRegistry fulfillments;
    private final AdminEvents events;
    private final Clock clock;

    public CatalogService(ProductRepository products, CatalogSync sync, FulfillmentRegistry fulfillments,
            AdminEvents events, Clock clock) {
        this.products = products;
        this.sync = sync;
        this.fulfillments = fulfillments;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PublicProduct> publicCatalog() {
        List<BillingPrice> prices = products.activePrices();
        return products.products().stream().filter(p -> p.active() && p.purchasable())
                .map(p -> toPublic(p, prices)).filter(p -> !p.prices().isEmpty()).toList();
    }

    /** Every product on sale, with whether this account may buy it and why not (never hidden). */
    @Transactional(readOnly = true)
    public List<AccountProduct> forAccount(List<String> roles) {
        List<BillingPrice> prices = products.activePrices();
        return products.products().stream().filter(p -> p.active() && p.purchasable())
                .map(p -> toPublic(p, prices)).filter(pp -> !pp.prices().isEmpty())
                .map(pp -> {
                    BillingProduct p = products.productByCode(pp.code()).orElseThrow();
                    boolean eligible = p.eligibleRoles().isEmpty() || p.eligibleRoles().stream().anyMatch(roles::contains);
                    return new AccountProduct(pp, eligible, eligible ? null : "ROLE_REQUIRED");
                }).toList();
    }

    private static PublicProduct toPublic(BillingProduct p, List<BillingPrice> prices) {
        List<PublicPrice> mine = prices.stream().filter(x -> x.productId().equals(p.id()))
                .map(x -> new PublicPrice(x.id(), x.amountHtCents(), x.vatCents(), x.amountHtCents() + x.vatCents(),
                        x.currency(), x.billingInterval().name(), x.trialDays()))
                .toList();
        return new PublicProduct(p.code(), p.displayName(), p.description(), p.features(), p.kind().name(),
                p.family(), p.tier(), mine);
    }

    @Transactional(readOnly = true)
    public List<AdminProduct> adminList() {
        return products.products().stream().map(p -> new AdminProduct(p, products.prices(p.id()))).toList();
    }

    @Transactional(readOnly = true)
    public AdminProduct adminGet(UUID id) {
        BillingProduct p = find(id);
        return new AdminProduct(p, products.prices(id));
    }

    @Transactional
    public AdminProduct create(UUID admin, ProductRequest r) {
        BillingProduct p = new BillingProduct(null, r.code(), r.displayName(), r.description(),
                features(or(r.features(), List.of())), r.kind(), r.family(),
                or(r.tier(), 1), or(r.fulfillments(), List.of()), or(r.grantsRoles(), List.of()),
                or(r.config(), Map.of()), or(r.eligibleRoles(), List.of()), or(r.purchasable(), false),
                or(r.active(), false), or(r.sortOrder(), 0), null, null);
        validate(p, true);
        Instant now = clock.instant();
        UUID id;
        try {
            id = products.insert(p, now);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_EXISTS", "A product already has this code.");
        }
        events.record(admin, "product:" + id, "PRODUCT_CREATED", Map.of("code", p.code()), now);
        return adminGet(id);
    }

    @Transactional
    public AdminProduct update(UUID admin, UUID id, ProductRequest r) {
        BillingProduct o = find(id);
        BillingProduct p = new BillingProduct(id, o.code(), or(r.displayName(), o.displayName()),
                r.description() != null ? r.description() : o.description(),
                r.features() != null ? features(r.features()) : o.features(), o.kind(), or(r.family(), o.family()),
                or(r.tier(), o.tier()), or(r.fulfillments(), o.fulfillments()), or(r.grantsRoles(), o.grantsRoles()),
                or(r.config(), o.config()), or(r.eligibleRoles(), o.eligibleRoles()),
                or(r.purchasable(), o.purchasable()), or(r.active(), o.active()), or(r.sortOrder(), o.sortOrder()),
                o.createdAt(), o.updatedAt());
        validate(p, false);
        Instant now = clock.instant();
        products.update(p, now);
        events.record(admin, "product:" + id, "PRODUCT_UPDATED", Map.of("code", p.code()), now);
        return adminGet(id);
    }

    @Transactional
    public AdminProduct addPrice(UUID admin, UUID productId, PriceRequest r) {
        BillingProduct p = find(productId);
        BillingPrice.Interval interval = r.billingInterval() != null ? r.billingInterval()
                : p.kind() == BillingProduct.Kind.ONE_OFF ? BillingPrice.Interval.NONE : BillingPrice.Interval.MONTH;
        BillingPrice price = new BillingPrice(null, productId, or(r.amountHtCents(), -1), or(r.vatRateBp(), 2000), "EUR",
                interval, r.externalPriceRef(), r.externalPriceRefTest(), or(r.trialDays(), 0),
                or(r.trialRequiresPaymentMethod(), true), false, null);
        List<ApiException.FieldError> errors = new ArrayList<>();
        if (price.amountHtCents() < 0) {
            errors.add(new ApiException.FieldError("amountHtCents", "REQUIRED", "Amount excluding VAT, in cents, ≥ 0."));
        }
        if (price.vatRateBp() < 0 || price.vatRateBp() > 10_000) {
            errors.add(new ApiException.FieldError("vatRateBp", "OUT_OF_BOUNDS", "0 to 10000 (2000 = 20 %)."));
        }
        boolean recurring = p.kind() == BillingProduct.Kind.SUBSCRIPTION;
        if (recurring == (interval == BillingPrice.Interval.NONE)) {
            errors.add(new ApiException.FieldError("billingInterval", "INVALID",
                    recurring ? "MONTH or YEAR for a subscription." : "NONE for a one-off product."));
        }
        if (price.trialDays() < 0 || price.trialDays() > 365 || (!recurring && price.trialDays() > 0)) {
            errors.add(new ApiException.FieldError("trialDays", "INVALID", "0 to 365, subscriptions only."));
        }
        if (!errors.isEmpty()) {
            throw ApiException.validation(errors);
        }
        Instant now = clock.instant();
        UUID priceId = products.insertPrice(price, now);
        if (Boolean.TRUE.equals(r.active())) {
            products.setPriceActive(products.price(priceId).orElseThrow(), true);
        }
        events.record(admin, "product:" + productId, "PRICE_ADDED",
                Map.of("price", priceId.toString(), "amountHtCents", price.amountHtCents()), now);
        // its price at the provider, on each channel, once committed (a failure is caught up by reconcile)
        sync.afterCommit(() -> sync.price(priceId));
        return adminGet(productId);
    }

    /** A price is never edited (a used price is immutable): only activated, deactivated, or given its provider ref. */
    @Transactional
    public AdminProduct updatePrice(UUID admin, UUID priceId, PriceRequest r) {
        BillingPrice price = products.price(priceId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such price."));
        if (r.amountHtCents() != null || r.vatRateBp() != null || r.billingInterval() != null || r.trialDays() != null
                || r.trialRequiresPaymentMethod() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "PRICE_IMMUTABLE",
                    "A price does not change: add a new price and activate it.");
        }
        if (r.externalPriceRef() != null) {
            products.setExternalRef(priceId, r.externalPriceRef().strip(), true);
        }
        if (r.externalPriceRefTest() != null) {
            products.setExternalRef(priceId, r.externalPriceRefTest().strip(), false);
        }
        if (r.active() != null) {
            List<BillingPrice> before = products.activePrices().stream()
                    .filter(x -> x.productId().equals(price.productId())
                            && x.billingInterval() == price.billingInterval() && !x.id().equals(priceId)).toList();
            products.setPriceActive(price, r.active());
            // no longer sold: archived at the provider (its subscriptions go on)
            List<BillingPrice> retired = r.active() ? before : List.of(price);
            sync.afterCommit(() -> retired.forEach(sync::archive));
        }
        events.record(admin, "product:" + price.productId(), "PRICE_UPDATED",
                Map.of("price", priceId.toString(), "active", String.valueOf(r.active())), clock.instant());
        return adminGet(price.productId());
    }

    /** The list as typed: each item trimmed, the empty ones dropped. */
    private static List<String> features(List<String> items) {
        return items.stream().filter(java.util.Objects::nonNull).map(String::strip).filter(f -> !f.isEmpty()).toList();
    }

    private void validate(BillingProduct p, boolean creating) {
        List<ApiException.FieldError> errors = new ArrayList<>();
        if (p.features().size() > 8 || p.features().stream().anyMatch(f -> f.length() > 120)) {
            errors.add(new ApiException.FieldError("features", "INVALID", "At most 8 items of 120 characters."));
        }
        if (creating && (p.code() == null || !CODE.matcher(p.code()).matches())) {
            errors.add(new ApiException.FieldError("code", "INVALID", "Lowercase letters, digits and dashes."));
        }
        if (p.displayName() == null || p.displayName().isBlank()) {
            errors.add(new ApiException.FieldError("displayName", "REQUIRED", "Required."));
        }
        if (p.kind() == null) {
            errors.add(new ApiException.FieldError("kind", "REQUIRED", "SUBSCRIPTION or ONE_OFF."));
        }
        if (p.family() == null || !FAMILY.matcher(p.family()).matches()) {
            errors.add(new ApiException.FieldError("family", "INVALID", "Uppercase, e.g. BASE."));
        }
        if (p.fulfillments().isEmpty()) {
            errors.add(new ApiException.FieldError("fulfillments", "REQUIRED", "What the product does once paid."));
        }
        if (!ROLES.containsAll(p.eligibleRoles())) {
            errors.add(new ApiException.FieldError("eligibleRoles", "INVALID", "Known roles only."));
        }
        if (errors.isEmpty()) {
            fulfillments.problems(p).forEach(m -> errors.add(new ApiException.FieldError("fulfillments", "INVALID", m)));
        }
        if (!errors.isEmpty()) {
            throw ApiException.validation(errors);
        }
    }

    private BillingProduct find(UUID id) {
        return products.product(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such product."));
    }

    private static <T> T or(T v, T fallback) {
        return v != null ? v : fallback;
    }
}
