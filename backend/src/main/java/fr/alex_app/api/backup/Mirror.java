package fr.alex_app.api.backup;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

import fr.alex_app.api.backup.auth.BackupPrincipal;
import fr.alex_app.api.common.ApiException;

/**
 * The account's mirror as a write sees it, locked for the transaction (FOR UPDATE: commits of one account are
 * serialised), with the checks every write makes (BACKUP-SPEC.md §5): it exists, this plugin reads its format, the
 * device writes to this vault (X-Vault-Id) at the current epoch (X-Vault-Epoch), and no rotation is pending.
 */
record Mirror(UUID vaultId, String storagePrefix, long epoch, long seq, long headN, byte[] headToken,
        boolean rotationRequired, int formatVersion) {

    static final String VAULT_HEADER = "X-Vault-Id";
    static final String EPOCH_HEADER = "X-Vault-Epoch";

    /** Locks the caller's mirror; the transaction must already be bound to the account (BackupRls). */
    static Mirror lock(JdbcClient jdbc, BackupPrincipal who) {
        Mirror m = jdbc.sql("""
                SELECT vault_id, storage_prefix, epoch, seq, head_n, head_token, rotation_required, format_version
                FROM backup_vault WHERE user_id = :user FOR UPDATE""")
                .param("user", who.userId())
                .query((rs, n) -> new Mirror(rs.getObject("vault_id", UUID.class), rs.getString("storage_prefix"),
                        rs.getLong("epoch"), rs.getLong("seq"), rs.getLong("head_n"), rs.getBytes("head_token"),
                        rs.getBoolean("rotation_required"), rs.getInt("format_version")))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_VAULT", "This account has no mirror yet."));
        if (m.formatVersion() > who.client().maxFormat()) {
            throw new ApiException(HttpStatus.CONFLICT, "FORMAT_UNSUPPORTED",
                    "Another device writes a newer format: update the e-actes plugin on this device.");
        }
        return m;
    }

    /** A write names the vault and epoch it was prepared for: a replaced mirror or a new epoch refuses it. */
    void checkWrite(String vaultHeader, String epochHeader) {
        if (vaultHeader == null || !vaultHeader.equals(vaultId.toString())) {
            throw new ApiException(HttpStatus.CONFLICT, "VAULT_MISMATCH",
                    "This mirror is not the one the device was writing to (replaced from another device?).");
        }
        if (rotationRequired) {
            throw new ApiException(HttpStatus.CONFLICT, "ROTATION_REQUIRED",
                    "A device was removed: the keys must be renewed before any write.");
        }
        if (epochHeader == null || !epochHeader.equals(Long.toString(epoch))) {
            throw new ApiException(HttpStatus.CONFLICT, "EPOCH_CHANGED", "The current key epoch is " + epoch + ".");
        }
    }
}
