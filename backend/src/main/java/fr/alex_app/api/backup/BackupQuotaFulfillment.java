package fr.alex_app.api.backup;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import fr.alex_app.api.billing.BillingMail;
import fr.alex_app.api.billing.catalog.BillingProduct;
import fr.alex_app.api.billing.entitlement.EntitlementRepository;
import fr.alex_app.api.billing.fulfillment.Fulfillment;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * "BACKUP_QUOTA" (CONCEPTION-facturation.md §F19): the offer's backup volume (`config.backup_quota_bytes`, 10 GB)
 * while subscribed, trial included. At the end, unless CUSTOMER stays by another right: quota 0 (no more uploads),
 * the backups kept `backup.retention-after-end` (30 days, reminders), then erased with the account kept. A new
 * subscription before then cancels the erasure.
 */
@Component
public class BackupQuotaFulfillment implements Fulfillment {

    static final String RETENTION = BackupRetentionSettings.RETENTION;
    static final long MAX_QUOTA = 10_000_000_000_000L;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.of("Europe/Paris"));

    private final JdbcClient jdbc;
    private final EntitlementRepository rights;
    private final BackupPurge purge;
    private final BillingMail mail;
    private final AppSettings settings;
    private final TransactionTemplate tx;
    private final Clock clock;

    BackupQuotaFulfillment(JdbcClient jdbc, EntitlementRepository rights, BackupPurge purge, BillingMail mail,
            AppSettings settings, TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.rights = rights;
        this.purge = purge;
        this.mail = mail;
        this.settings = settings;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public String code() {
        return "BACKUP_QUOTA";
    }

    @Override
    public List<String> validateConfig(BillingProduct product) {
        List<String> out = new ArrayList<>();
        Object q = product.config().get("backup_quota_bytes");
        if (!(q instanceof Number n) || n.longValue() <= 0 || n.longValue() > MAX_QUOTA) {
            out.add("config.backup_quota_bytes: a positive number of bytes");
        }
        return out;
    }

    @Override
    public void onTrialStarted(Subscription s) {
        grant(s.userId(), s.product());
    }

    @Override
    public void onSubscriptionStarted(Subscription s) {
        grant(s.userId(), s.product());
    }

    @Override
    public void onSubscriptionRenewed(Subscription s) {
        grant(s.userId(), s.product());
    }

    @Override
    public void onSubscriptionChanged(Subscription s, BillingProduct from, BillingProduct to) {
        if (to.fulfillments().contains(code())) {
            grant(s.userId(), to);
        } else {
            ended(s.userId());
        }
    }

    @Override
    public void onSubscriptionEnded(Subscription s) {
        ended(s.userId());
    }

    /** The offer's volume (never lowering a larger quota set by the admin), and no erasure pending. */
    private void grant(UUID userId, BillingProduct product) {
        long quota = ((Number) product.config().get("backup_quota_bytes")).longValue();
        jdbc.sql("""
                UPDATE app_user SET backup_quota_bytes = GREATEST(backup_quota_bytes, :q), updated_at = :now WHERE id = :u""")
                .param("q", quota).param("u", userId).param("now", ts(clock.instant())).update();
        jdbc.sql("DELETE FROM backup_retention WHERE user_id = :u").param("u", userId).update();
    }

    private void ended(UUID userId) {
        Instant now = clock.instant();
        if (rights.liveRoles(userId, now).contains("CUSTOMER")) {
            return;
        }
        jdbc.sql("UPDATE app_user SET backup_quota_bytes = 0, updated_at = :now WHERE id = :u")
                .param("u", userId).param("now", ts(now)).update();
        Instant purgeAfter = now.plus(settings.duration(RETENTION));
        jdbc.sql("""
                INSERT INTO backup_retention (user_id, ended_at, purge_after) VALUES (:u, :now, :p)
                ON CONFLICT (user_id) DO NOTHING""")
                .param("u", userId).param("now", ts(now)).param("p", ts(purgeAfter)).update();
        mail.send(userId, Template.BACKUP_RETENTION_STARTED, "/tarifs", Map.of("date", DAY.format(purgeAfter)));
    }

    /** Reminders at D − 7, erasure at the date. */
    @Scheduled(cron = "0 30 4 * * *", zone = "Europe/Paris")
    public void run() {
        Instant now = clock.instant();
        tx.executeWithoutResult(s -> jdbc.sql("""
                SELECT user_id, purge_after FROM backup_retention
                WHERE reminder_sent_at IS NULL AND purge_after > :now AND purge_after <= :soon FOR UPDATE SKIP LOCKED""")
                .param("now", ts(now)).param("soon", ts(now.plus(Duration.ofDays(7))))
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getObject(2, java.time.OffsetDateTime.class)))
                .list().forEach(e -> {
                    mail.send(e.getKey(), Template.BACKUP_RETENTION_ENDING, "/tarifs",
                            Map.of("date", DAY.format(e.getValue().toInstant())));
                    jdbc.sql("UPDATE backup_retention SET reminder_sent_at = :now WHERE user_id = :u")
                            .param("u", e.getKey()).param("now", ts(now)).update();
                }));
        List<UUID> due = jdbc.sql("SELECT user_id FROM backup_retention WHERE purge_after <= :now")
                .param("now", ts(now)).query(UUID.class).list();
        for (UUID userId : due) {
            tx.executeWithoutResult(s -> {
                if (jdbc.sql("DELETE FROM backup_retention WHERE user_id = :u AND purge_after <= :now")
                        .param("u", userId).param("now", ts(now)).update() == 0) {
                    return;
                }
                purge.purgeAccountBackups(userId);
                mail.send(userId, Template.BACKUP_ERASED, "/tarifs", Map.of());
            });
        }
    }
}
