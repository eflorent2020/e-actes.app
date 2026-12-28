package fr.alex_app.api.billing.reporting;

import java.time.Instant;

/**
 * Deferred revenue (CONCEPTION-facturation.md §F12), given by each module for what it sold and did not deliver
 * yet: unused AI credits (module llm), the unexpired part of paid subscription periods (billing).
 */
public interface DeferredRevenueSource {

    String label();

    /** Excluding VAT, in cents, at `at`. */
    long amountHtCents(Instant at);
}
