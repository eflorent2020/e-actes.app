package fr.alex_app.api.backup;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Row Level Security of the backup tables (V5__backup.sql): binds the current transaction to one account. Every
 * backup query runs inside a transaction that called {@link #bind} first, with the account of the verified access
 * token (never a value sent by the client). The setting is transaction-local: it cannot leak to the next user of the
 * pooled connection.
 */
@Component
public class BackupRls {

    private final JdbcClient jdbc;

    public BackupRls(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void bind(UUID userId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("backup queries need a transaction (RLS setting is transaction-local)");
        }
        jdbc.sql("SELECT set_config('eactes.user_id', :user, true)").param("user", userId.toString())
                .query(String.class).single();
    }
}
