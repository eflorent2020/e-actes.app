package fr.alex_app.api.billing.reporting;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The billing's dashboard (§F15): revenue excluding VAT per product and month, subscribers, unpaid, disputes. */
@Component
public class BillingDashboard implements DeferredRevenueSource {

    private final JdbcClient jdbc;
    private final org.springframework.beans.factory.ObjectProvider<DeferredRevenueSource> sources;
    private final Clock clock;

    public BillingDashboard(JdbcClient jdbc, org.springframework.beans.factory.ObjectProvider<DeferredRevenueSource> sources,
            Clock clock) {
        this.jdbc = jdbc;
        this.sources = sources;
        this.clock = clock;
    }

    @Override
    public String label() {
        return "subscriptions";
    }

    /** The part of each paid period still to come, at the period's price excluding VAT. */
    @Override
    public long amountHtCents(Instant at) {
        return jdbc.sql("""
                SELECT COALESCE(sum(i.total_ht_cents * EXTRACT(EPOCH FROM (i.period_end - :at))
                                    / NULLIF(EXTRACT(EPOCH FROM (i.period_end - i.period_start)), 0)), 0)::bigint
                FROM invoice i
                WHERE i.livemode AND i.kind = 'INVOICE' AND i.subscription_id IS NOT NULL AND i.period_start <= :at
                  AND i.period_end > :at""")
                .param("at", ts(at)).query(Long.class).single();
    }

    public Map<String, Object> dashboard(Instant from, Instant to) {
        Instant now = clock.instant();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", from);
        out.put("to", to);
        out.put("revenueByProductAndMonth", jdbc.sql("""
                SELECT p.code AS product, to_char(i.issued_at AT TIME ZONE 'Europe/Paris', 'YYYY-MM') AS month,
                       sum(CASE WHEN i.kind = 'INVOICE' THEN i.total_ht_cents ELSE -i.total_ht_cents END) AS ht_cents,
                       count(*) AS documents
                FROM invoice i
                LEFT JOIN billing_order o ON o.id = i.order_id
                LEFT JOIN billing_subscription s ON s.id = i.subscription_id
                JOIN billing_product p ON p.id = COALESCE(o.product_id, s.product_id)
                WHERE i.livemode AND i.issued_at >= :from AND i.issued_at < :to
                GROUP BY 1, 2 ORDER BY 2, 1""").param("from", ts(from)).param("to", ts(to)).query().listOfRows());
        out.put("subscribersByProduct", jdbc.sql("""
                SELECT p.code AS product, s.status, count(*) AS subscriptions
                FROM billing_subscription s JOIN billing_product p ON p.id = s.product_id
                WHERE s.livemode AND s.status IN ('TRIALING', 'ACTIVE', 'PAST_DUE') GROUP BY 1, 2 ORDER BY 1, 2""").query().listOfRows());
        out.put("pastDue", jdbc.sql("SELECT count(*) FROM billing_subscription WHERE livemode AND status = 'PAST_DUE'")
                .query(Long.class).single());
        out.put("disputes", jdbc.sql("SELECT count(*) FROM billing_order WHERE livemode AND status = 'DISPUTED'")
                .query(Long.class).single());
        out.put("failedEvents", jdbc.sql("SELECT count(*) FROM payment_event WHERE status = 'FAILED'")
                .query(Long.class).single());
        Map<String, Long> deferred = new LinkedHashMap<>();
        deferred.put(label(), amountHtCents(now));
        for (DeferredRevenueSource s : sources.orderedStream().toList()) {
            if (!s.label().equals(label())) {
                deferred.put(s.label(), s.amountHtCents(now));
            }
        }
        out.put("deferredRevenueHtCents", deferred);
        return out;
    }
}
