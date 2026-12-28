package fr.alex_app.api.billing.entitlement;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.fulfillment.Fulfillment;

/**
 * "ROLE": the product grants managed roles (§F4), one right per role. A subscription's rights live from its trial
 * or start to its end; a change of level only touches the difference (from the AI offer to the BYOK one: LLM_ROUTER
 * goes, CUSTOMER stays).
 */
@Component
class RoleFulfillment implements Fulfillment {

    private final RoleSync roles;
    private final EntitlementRepository rights;
    private final Clock clock;

    RoleFulfillment(RoleSync roles, EntitlementRepository rights, Clock clock) {
        this.roles = roles;
        this.rights = rights;
        this.clock = clock;
    }

    @Override
    public String code() {
        return "ROLE";
    }

    @Override
    public List<String> validateConfig(BillingProduct product) {
        List<String> out = new ArrayList<>();
        if (product.grantsRoles().isEmpty()) {
            out.add("grantsRoles: at least one role");
        }
        product.grantsRoles().stream().filter(r -> !roles.managedRoles().contains(r))
                .forEach(r -> out.add("grantsRoles: " + r + " is not a managed role"));
        return out;
    }

    @Override
    public void onTrialStarted(Subscription s) {
        ensure(s, s.product());
    }

    @Override
    public void onSubscriptionStarted(Subscription s) {
        ensure(s, s.product());
    }

    @Override
    public void onSubscriptionRenewed(Subscription s) {
        ensure(s, s.product());
    }

    @Override
    public void onSubscriptionChanged(Subscription s, BillingProduct from, BillingProduct to) {
        Set<String> keep = Set.copyOf(to.fulfillments().contains("ROLE") ? to.grantsRoles() : List.of());
        for (Entitlement e : live(s.id())) {
            if (!keep.contains(e.role())) {
                rights.endGroup(e.grantGroup(), clock.instant());
            }
        }
        ensure(s, to);
    }

    @Override
    public void onSubscriptionEnded(Subscription s) {
        for (Entitlement e : live(s.id())) {
            rights.endGroup(e.grantGroup(), clock.instant());
        }
        roles.sync(s.userId());
    }

    /** One live right per role of the product for this subscription, then the roles. */
    private void ensure(Subscription s, BillingProduct product) {
        if (!product.fulfillments().contains("ROLE")) {
            roles.sync(s.userId());
            return;
        }
        Set<String> present = new java.util.HashSet<>();
        live(s.id()).forEach(e -> present.add(e.role()));
        for (String role : product.grantsRoles()) {
            if (!present.contains(role)) {
                rights.insert(s.userId(), role, product.id(), Entitlement.Source.SUBSCRIPTION, s.id(), clock.instant(),
                        null, null, null, UUID.randomUUID());
            }
        }
        roles.sync(s.userId());
    }

    private List<Entitlement> live(UUID subscriptionId) {
        return rights.liveOfSubscription(subscriptionId, clock.instant());
    }
}
