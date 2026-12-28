package fr.alex_app.api.backup;

import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Account deletion erases the backup at once (BACKUP-SPEC.md §10): the rows go with the account (ON DELETE CASCADE),
 * and the mirror's S3 prefix is queued in backup_purge, in the same transaction, for the erasing task. The queue
 * keeps the prefix only, never a link to the account.
 */
@Component
public class BackupPurge {

    /** Published when a prefix was queued: the erasing task starts once the transaction commits. */
    public record Queued() {
    }

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final ApplicationEventPublisher events;

    public BackupPurge(JdbcClient jdbc, BackupRls rls, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.rls = rls;
        this.events = events;
    }

    /**
     * Erases every backup of an account that stays (end of the 30 days kept after a subscription, §F19): the S3
     * prefix is queued, the rows deleted (the vault's children go with it). Inside a transaction.
     */
    public void purgeAccountBackups(UUID userId) {
        beforeAccountDeletion(userId);
        for (String table : new String[] {"backup_gc", "backup_usage", "backup_usage_daily", "backup_alert",
                "backup_confirmation", "backup_vault"}) {
            jdbc.sql("DELETE FROM " + table + " WHERE user_id = :user").param("user", userId).update();
        }
    }

    /** Call inside the deleting transaction, before the account row is deleted. */
    public void beforeAccountDeletion(UUID userId) {
        rls.bind(userId);
        if (jdbc.sql("""
                INSERT INTO backup_purge (storage_prefix)
                SELECT storage_prefix FROM backup_vault WHERE user_id = :user
                ON CONFLICT (storage_prefix) DO NOTHING""")
                .param("user", userId).update() > 0) {
            events.publishEvent(new Queued());
        }
    }
}
