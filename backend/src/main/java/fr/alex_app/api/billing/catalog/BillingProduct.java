package fr.alex_app.api.billing.catalog;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What is sold (CONCEPTION-facturation.md §F2): its family, what happens once paid (fulfillments), who may buy. */
public record BillingProduct(UUID id, String code, String displayName, String description, Kind kind, String family,
        int tier, List<String> fulfillments, List<String> grantsRoles, Map<String, Object> config,
        List<String> eligibleRoles, boolean purchasable, boolean active, int sortOrder, Instant createdAt,
        Instant updatedAt) {

    public enum Kind {
        SUBSCRIPTION, ONE_OFF
    }

    public String configString(String key) {
        Object v = config.get(key);
        return v == null ? null : v.toString();
    }
}
