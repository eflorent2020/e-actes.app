package fr.alex_app.api.billing.entitlement;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.fulfillment.Fulfillment;

/**
 * "ROLE": the product grants managed roles (one right per role, §F4). The rights themselves are written by
 * EntitlementService (and, with the payment phase, by the subscription events); this checks the product.
 */
@Component
class RoleFulfillment implements Fulfillment {

    private final RoleSync roles;

    RoleFulfillment(RoleSync roles) {
        this.roles = roles;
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
}
