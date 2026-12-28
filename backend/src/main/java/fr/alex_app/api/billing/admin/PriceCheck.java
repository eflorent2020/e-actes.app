package fr.alex_app.api.billing.admin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import fr.alex_app.api.billing.catalog.BillingPrice;

/** Our price against the provider's (§F13 `POST /admin/billing/prices/{id}/check`). (pure, tested) */
public final class PriceCheck {

    private PriceCheck() {
    }

    /** The differences found; empty when everything the provider told matches (a field it did not give is not compared). */
    public static List<String> differences(BillingPrice price, String ref, Map<String, Object> remote) {
        List<String> out = new ArrayList<>();
        if (ref == null) {
            out.add("externalPriceRef: none");
            return out;
        }
        if (remote.isEmpty()) {
            out.add("provider: unknown price");
            return out;
        }
        // the provider collects the amount VAT included (alex-app.fr invoices; no tax computed by the provider)
        compare(out, remote, "amountTtcCents", price.amountHtCents() + price.vatCents());
        compare(out, remote, "currency", price.currency());
        compare(out, remote, "interval", price.billingInterval().name());
        if (Boolean.FALSE.equals(remote.get("active"))) {
            out.add("active: the price is archived at the provider");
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
