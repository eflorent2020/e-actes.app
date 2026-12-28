package fr.alex_app.api.billing.admin;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.billing.checkout.CheckoutService;
import fr.alex_app.api.billing.subscription.SubscriptionService;
import fr.alex_app.api.common.AdminEvents;

/**
 * Purge of the test channel's data (MODOP-Stripe.md): its running subscriptions end (rights withdrawn), what its
 * orders gave is taken back, its invoices and their numbering, its trials, customers and events are deleted. The
 * orders and subscriptions stay, as history of the test channel. The live channel is never touched.
 */
@Service
public class TestDataPurge {

    private final SubscriptionService subscriptions;
    private final CheckoutService checkout;
    private final JdbcClient jdbc;
    private final AdminEvents events;
    private final Clock clock;

    public TestDataPurge(SubscriptionService subscriptions, CheckoutService checkout, JdbcClient jdbc,
            AdminEvents events, Clock clock) {
        this.subscriptions = subscriptions;
        this.checkout = checkout;
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Map<String, Object> purge(UUID admin) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("subscriptionsEnded", subscriptions.endTestSubscriptions());
        out.put("ordersTakenBack", checkout.neutralizeTestOrders());
        // credit notes before the invoices they correct
        int notes = jdbc.sql("DELETE FROM invoice WHERE NOT livemode AND corrects_invoice_id IS NOT NULL").update();
        out.put("invoicesDeleted", notes + jdbc.sql("DELETE FROM invoice WHERE NOT livemode").update());
        jdbc.sql("DELETE FROM invoice_sequence WHERE series IN ('TF', 'TAV')").update();
        out.put("trialsDeleted", jdbc.sql("DELETE FROM trial_usage WHERE NOT livemode").update());
        out.put("customersDeleted", jdbc.sql("DELETE FROM payment_customer WHERE provider LIKE '%\\_TEST'").update());
        out.put("eventsDeleted", jdbc.sql("DELETE FROM payment_event WHERE provider LIKE '%\\_TEST'").update());
        events.record(admin, "billing-test-data", "TEST_DATA_PURGED", out, clock.instant());
        return out;
    }
}
