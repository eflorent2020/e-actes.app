package fr.alex_app.api.billing.fulfillment;

import java.util.List;

import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.entitlement.Entitlement;

/**
 * What a product does once paid or granted (CONCEPTION-facturation.md §F3), implemented by the business modules
 * (billing knows no tokens, models nor backups). Called inside the transaction of the event. Order and subscription
 * callbacks arrive with the payment phase.
 */
public interface Fulfillment {

    /** "ROLE", "LLM_ALLOWANCE", "LLM_CREDITS", "BACKUP_QUOTA". */
    String code();

    /** Checks the product's `config` for this fulfillment; returns the problems (empty = fine). */
    default List<String> validateConfig(BillingProduct product) {
        return List.of();
    }

    /** An admin granted the product by hand (§F4); `rows` are the rights created, one per role. */
    default void onAdminGrant(BillingProduct product, List<Entitlement> rows) {
    }

    default void onAdminGrantEnded(BillingProduct product, List<Entitlement> rows) {
    }
}
