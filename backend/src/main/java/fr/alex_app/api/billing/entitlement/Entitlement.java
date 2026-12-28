package fr.alex_app.api.billing.entitlement;

import java.time.Instant;
import java.util.UUID;

/** "This account has this role, for this reason, until then" (CONCEPTION-facturation.md §F4). */
public record Entitlement(UUID id, UUID userId, String role, UUID productId, String productCode, Source source,
        UUID subscriptionId, Instant validFrom, Instant validUntil, Instant endedAt, UUID grantedBy, String reason,
        UUID grantGroup) {

    public enum Source {
        SUBSCRIPTION, ADMIN
    }

    public boolean liveAt(Instant now) {
        return endedAt == null && !validFrom.isAfter(now) && (validUntil == null || validUntil.isAfter(now));
    }
}
