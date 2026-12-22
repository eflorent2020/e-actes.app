package app.eactes.api.backup;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Account deletion erases the backup at once (BACKUP-SPEC.md §10): the rows go with the account (ON DELETE CASCADE),
 * and the mirror's S3 prefix is queued in backup_purge, in the same transaction, for the erasing task. The queue
 * keeps the prefix only, never a link to the account.
 */
@Component
public class BackupPurge {

    private final JdbcClient jdbc;
    private final BackupRls rls;

    public BackupPurge(JdbcClient jdbc, BackupRls rls) {
        this.jdbc = jdbc;
        this.rls = rls;
    }

    /** Call inside the deleting transaction, before the account row is deleted. */
    public void beforeAccountDeletion(UUID userId) {
        rls.bind(userId);
        jdbc.sql("""
                INSERT INTO backup_purge (storage_prefix)
                SELECT storage_prefix FROM backup_vault WHERE user_id = :user
                ON CONFLICT (storage_prefix) DO NOTHING""")
                .param("user", userId).update();
    }
}
