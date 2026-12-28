package fr.alex_app.api.billing.entitlement;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.UserRepository;
import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.catalog.ProductRepository;
import fr.alex_app.api.billing.fulfillment.FulfillmentRegistry;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;

/** Rights granted and ended (CONCEPTION-facturation.md §F4): by an admin now, by subscriptions with the payments. */
@Service
public class EntitlementService {

    private final EntitlementRepository entitlements;
    private final ProductRepository products;
    private final UserRepository users;
    private final FulfillmentRegistry fulfillments;
    private final RoleSync roles;
    private final AdminEvents events;
    private final Clock clock;

    public EntitlementService(EntitlementRepository entitlements, ProductRepository products, UserRepository users,
            FulfillmentRegistry fulfillments, RoleSync roles, AdminEvents events, Clock clock) {
        this.entitlements = entitlements;
        this.products = products;
        this.users = users;
        this.fulfillments = fulfillments;
        this.roles = roles;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Entitlement> forUser(UUID userId) {
        return entitlements.forUser(userId);
    }

    /**
     * An admin grants a product by hand (trial, partner, gesture): one right per role of the product, then the
     * product's other fulfillments, then the roles. Returns the rights created.
     */
    @Transactional
    public List<Entitlement> grantByAdmin(UUID admin, UUID userId, String productCode, Instant validUntil,
            String reason) {
        Instant now = clock.instant();
        users.findById(userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such user."));
        BillingProduct product = products.productByCode(productCode)
                .filter(p -> p.fulfillments().contains("ROLE"))
                .orElseThrow(() -> ApiException.validation("productCode", "UNKNOWN", "A product that grants a role."));
        if (reason == null || reason.isBlank() || reason.length() > 500) {
            throw ApiException.validation("reason", "REQUIRED", "Why (kept in the audit trail), up to 500 characters.");
        }
        if (validUntil != null && !validUntil.isAfter(now)) {
            throw ApiException.validation("validUntil", "IN_THE_PAST", "A date in the future, or none.");
        }
        UUID group = UUID.randomUUID();
        for (String role : product.grantsRoles()) {
            entitlements.insert(userId, role, product.id(), Entitlement.Source.ADMIN, null, now, validUntil, admin,
                    reason.strip(), group);
        }
        List<Entitlement> rows = entitlements.group(group);
        fulfillments.of(product).forEach(f -> f.onAdminGrant(product, rows));
        roles.sync(userId);
        events.record(admin, "user:" + userId, "ENTITLEMENT_GRANTED",
                Map.of("product", productCode, "validUntil", String.valueOf(validUntil), "reason", reason.strip()), now);
        return rows;
    }

    /** Ends a grant made by hand (every row of it); a subscription's rights end with the subscription. */
    @Transactional
    public void endByAdmin(UUID admin, UUID userId, UUID entitlementId) {
        Entitlement e = entitlements.find(entitlementId).filter(x -> x.userId().equals(userId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such right."));
        if (e.source() != Entitlement.Source.ADMIN) {
            throw new ApiException(HttpStatus.CONFLICT, "SUBSCRIPTION_RIGHT",
                    "This right comes from a subscription: cancel the subscription instead.");
        }
        end(e.grantGroup(), userId);
        events.record(admin, "user:" + userId, "ENTITLEMENT_ENDED", Map.of("entitlement", entitlementId.toString()),
                clock.instant());
    }

    /** Moves the end date of a grant made by hand. */
    @Transactional
    public void extend(UUID userId, UUID grantGroup, Instant validUntil) {
        entitlements.setValidUntil(grantGroup, validUntil);
        roles.sync(userId);
    }

    /** Closes a grant and gives its fulfillments their say, then resyncs the roles. */
    public void end(UUID grantGroup, UUID userId) {
        Instant now = clock.instant();
        List<Entitlement> rows = entitlements.group(grantGroup);
        entitlements.endGroup(grantGroup, now);
        if (!rows.isEmpty()) {
            products.product(rows.get(0).productId())
                    .ifPresent(p -> fulfillments.of(p).forEach(f -> f.onAdminGrantEnded(p, rows)));
        }
        roles.sync(userId);
    }

    /** Rights whose end date passed: closed, roles resynced (hourly, so an expiry takes effect within the hour). */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT2M")
    @Transactional
    public void expireDue() {
        for (Map.Entry<UUID, UUID> due : entitlements.due(clock.instant())) {
            end(due.getValue(), due.getKey());
        }
    }

    /** Grants made by hand that end within `within` (reminders). */
    @Transactional(readOnly = true)
    public List<Entitlement> endingSoon(String productCode, Duration within) {
        Instant now = clock.instant();
        List<Entitlement> out = new ArrayList<>();
        for (Entitlement e : entitlements.liveOfProduct(productCode, now)) {
            if (e.validUntil() != null && e.validUntil().isBefore(now.plus(within))) {
                out.add(e);
            }
        }
        return out;
    }
}
