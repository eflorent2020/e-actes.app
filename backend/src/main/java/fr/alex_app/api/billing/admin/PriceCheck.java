package fr.alex_app.api.billing.admin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import fr.alex_app.api.billing.catalog.BillingPrice;

/** Our price against the provider's (§F13 `POST /admin/billing/prices/{id}/check`). (pure, tested) */
final class PriceCheck {

    private PriceCheck() {
    }

    /** The differences found; empty when everything the provider told matches (a field it did not give is not compared). */
    static List<String> differences(BillingPrice price, Map<String, Object> remote) {
        List<String> out = new ArrayList<>();
        if (price.externalPriceRef() == null) {
            out.add("externalPriceRef: none");
            return out;
        }
        if (remote.isEmpty()) {
            out.add("provider: unknown price");
            return out;
        }
        compare(out, remote, "amountHtCents", price.amountHtCents());
        compare(out, remote, "currency", price.currency());
        compare(out, remote, "interval", price.billingInterval().name());
        compare(out, remote, "trialDays", price.trialDays());
        if (remote.containsKey("taxBehavior") && !"exclusive".equals(remote.get("taxBehavior"))) {
            out.add("taxBehavior: " + remote.get("taxBehavior") + " (expected exclusive: VAT added to the price)");
        }
        return out;
    }

    private static void compare(List<String> out, Map<String, Object> remote, String field, Object ours) {
        Object theirs = remote.get(field);
        if (theirs != null && !String.valueOf(theirs).equalsIgnoreCase(String.valueOf(ours))) {
            out.add(field + ": " + theirs + " at the provider, " + ours + " here");
        }
    }
}
