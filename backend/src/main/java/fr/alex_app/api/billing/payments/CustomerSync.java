package fr.alex_app.api.billing.payments;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import fr.alex_app.api.account.AccountService.BillingProfileSaved;
import fr.alex_app.api.account.BillingRepository;

/**
 * The account's customer at the payment provider (CONCEPTION-facturation.md §F9): created at the first checkout,
 * updated after each change of the billing profile through a queue (like the Outbox: a provider outage loses
 * nothing and never blocks the profile's form).
 */
@Component
public class CustomerSync {

    private static final Logger log = LoggerFactory.getLogger(CustomerSync.class);

    private final JdbcClient jdbc;
    private final BillingRepository profiles;
    private final Payments payments;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CustomerSync(JdbcClient jdbc, BillingRepository profiles, Payments payments, TransactionTemplate tx,
            Clock clock) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.payments = payments;
        this.tx = tx;
        this.clock = clock;
    }

    @EventListener
    void onProfileSaved(BillingProfileSaved e) {
        jdbc.sql("""
                INSERT INTO customer_sync_queue (user_id, requested_at) VALUES (:u, :now)
                ON CONFLICT (user_id) DO UPDATE SET requested_at = :now, attempts = 0, last_error = NULL""")
                .param("u", e.userId()).param("now", ts(clock.instant())).update();
    }

    /** The provider's customer of this account, created now when missing (checkout). */
    public String ensure(PaymentProvider provider, UUID userId) {
        String existing = jdbc.sql("SELECT external_id FROM payment_customer WHERE user_id = :u AND provider = :p")
                .param("u", userId).param("p", provider.code()).query(String.class).optional().orElse(null);
        if (existing != null) {
            return existing;
        }
        String id = provider.upsertCustomer(null, email(userId), billing(userId));
        jdbc.sql("""
                INSERT INTO payment_customer (user_id, provider, external_id, billing_synced_at) VALUES (:u, :p, :e, :now)
                ON CONFLICT (user_id, provider) DO NOTHING""")
                .param("u", userId).param("p", provider.code()).param("e", id).param("now", ts(clock.instant())).update();
        return id;
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT30S")
    public void drain() {
        List<PaymentProvider> channels = payments.all();
        if (channels.isEmpty()) {
            return;
        }
        List<UUID> due = jdbc.sql("SELECT user_id FROM customer_sync_queue WHERE attempts < 10 ORDER BY requested_at LIMIT 50")
                .query(UUID.class).list();
        for (UUID userId : due) {
            try {
                // the account's customer on each channel it has bought on (live, test)
                for (PaymentProvider provider : channels) {
                    String existing = jdbc.sql("SELECT external_id FROM payment_customer WHERE user_id = :u AND provider = :p")
                            .param("u", userId).param("p", provider.code()).query(String.class).optional().orElse(null);
                    if (existing != null) {
                        provider.upsertCustomer(existing, email(userId), billing(userId));
                    }
                }
                tx.executeWithoutResult(s -> {
                    jdbc.sql("UPDATE payment_customer SET billing_synced_at = :now WHERE user_id = :u")
                            .param("u", userId).param("now", ts(clock.instant())).update();
                    jdbc.sql("DELETE FROM customer_sync_queue WHERE user_id = :u").param("u", userId).update();
                });
            } catch (RuntimeException ex) {
                log.warn("customer sync of {} failed: {}", userId, ex.getClass().getSimpleName());
                jdbc.sql("UPDATE customer_sync_queue SET attempts = attempts + 1, last_error = :e WHERE user_id = :u")
                        .param("u", userId).param("e", ex.getClass().getSimpleName()).update();
            }
        }
    }

    private String email(UUID userId) {
        return jdbc.sql("SELECT email FROM app_user WHERE id = :u").param("u", userId).query(String.class).single();
    }

    private Map<String, Object> billing(UUID userId) {
        Map<String, Object> m = new LinkedHashMap<>();
        profiles.find(userId).ifPresent(b -> {
            m.put("company", b.company());
            m.put("address", b.address());
            m.put("siren", b.siren());
            if (b.siret() != null) {
                m.put("siret", b.siret());
            }
            if (b.vatNumber() != null) {
                m.put("vatNumber", b.vatNumber());
            }
        });
        return m;
    }
}
