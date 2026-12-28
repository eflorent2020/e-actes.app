package fr.alex_app.api.backup;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * Request and response bodies of /backup/v1. Binary fields (keys, envelopes, headers, ciphertexts) travel as
 * base64url without padding.
 */
public final class BackupDtos {

    private BackupDtos() {
    }

    public record KeyringIn(@NotNull String header, @NotNull String tag, @NotNull String envRec) {
    }

    public record DeviceIn(@NotNull String devicePub, @NotNull String envDev) {
    }

    /** PUT /vault: the new mirror, its epoch-0 keyring and the calling device's key and envelope. */
    public record CreateVaultRequest(@NotNull UUID vaultId, @NotNull String recoveryPub, String labelCiphertext,
            @NotNull @Valid KeyringIn keyring, @NotNull @Valid DeviceIn device) {
    }

    /** PUT /keyring/{epoch}/devices/{grantId}: the updated header and tag, and that device's key and envelope. */
    public record PutDeviceRequest(@NotNull String header, @NotNull String tag, @NotNull String devicePub,
            @NotNull String envDev) {
    }

    public record Usage(long quotaBytes, long storedBytes, long reservedBytes) {
    }

    /** PUT /keyring/{e}: a new epoch, wrapped for the recovery key and for each remaining device. */
    public record RotateRequest(@NotNull String header, @NotNull String tag, @NotNull String envRec, @NotNull String prevKey,
            @NotNull List<RotatedDevice> devices) {
    }

    public record RotatedDevice(@NotNull UUID grantId, @NotNull String envDev) {
    }

    /** The account's backup devices (GET /devices), for the plugin's list and its revocation button. */
    public record BackupDevice(UUID grantId, String name, boolean self, boolean holdsKey, String os, String diskEncryption,
            String clientVersion, Instant lastPushAt, Instant lastPullAt, Instant lastUsedAt) {
    }

    public record RevokeRequest(boolean wipe) {
    }

    /** POST /events: something a device saw (no file name, a count at most). */
    public record DeviceEvent(@NotNull @jakarta.validation.constraints.Pattern(regexp = "ROLLBACK_DETECTED|MASS_DELETE") String kind,
            @jakarta.validation.constraints.PositiveOrZero Integer files) {
    }

    public record LabelRequest(String displayLabel) {
    }

    /** Progressive re-encryption after a rotation: objects still under an older epoch, and the deadline. */
    public record Reencryption(long oldObjects, Instant before) {
    }

    public record ClientVersions(String minClientVersion, String nextMinClientVersion, Instant nextMinClientVersionAt,
            String recommendedClientVersion) {
    }

    public record Vault(UUID vaultId, String labelCiphertext, long epoch, String recoveryPub, long seq, long headN,
            String headToken, boolean rotationRequired, int formatVersion, int allowedFormat, Instant restoredAt,
            String displayLabel, Instant createdAt, Usage usage, ClientVersions client, Reencryption reencryption) {
    }

    /** GET /head: the light poll every open device makes every 10 minutes (BACKUP-SPEC.md §7.5). */
    public record Head(long headN, String headToken, long seq, long epoch, boolean rotationRequired, int formatVersion) {
    }

    public record DeviceKey(UUID grantId, String devicePub) {
    }

    /** GET /keyring: everything a device needs to verify the header, and its own envelope if it has one. */
    public record Keyring(long epoch, String header, String tag, String envRec, String prevKey, List<DeviceKey> devices,
            String envDev) {
    }

    // ---------- uploads (POST /objects:prepare, /objects/{id}:complete, /objects:download)

    /** epoch: the key epoch that encrypted it; omitted = current (needed only to adopt an older object). */
    /** @param known the device may have sent this object before (republishing): S3 is checked for adoption */
    public record ObjectAnnounce(@NotNull String objectId, long encryptedSize, @NotNull String sha256, Long epoch, Boolean known) {
    }

    public record CompleteRequest(@NotNull @jakarta.validation.constraints.Size(min = 1, max = 500) List<String> objectIds) {
    }

    public record PrepareRequest(@NotNull @jakarta.validation.constraints.Size(min = 1, max = 500) List<@Valid ObjectAnnounce> objects) {
    }

    /**
     * A presigned upload: send exactly these headers with the PUT. alreadyUploaded: S3 already holds exactly this
     * object (adopted, BACKUP-SPEC.md §5): nothing to send, no url.
     */
    public record UploadUrl(String objectId, String url, java.util.Map<String, List<String>> headers, Instant expiresAt,
            boolean alreadyUploaded) {
    }

    public record PrepareResponse(List<UploadUrl> uploads, Usage usage) {
    }

    public record DownloadRequest(@NotNull @jakarta.validation.constraints.Size(min = 1, max = 500) List<String> objectIds) {
    }

    public record DownloadUrl(String objectId, String url, long encryptedSize, long epoch) {
    }

    public record DownloadResponse(List<DownloadUrl> downloads) {
    }

    // ---------- commits (POST /files:commit) and the journal (GET /changes)

    public record CommitEntry(@NotNull UUID fileId, long baseRevision, @NotNull String meta, String objectId, boolean deleted) {
    }

    public record CommitRequest(long n, String prevToken, @NotNull String token, @NotNull String body,
            @NotNull @jakarta.validation.constraints.Size(min = 1, max = 20_000) List<@Valid CommitEntry> entries) {
    }

    public record Written(UUID fileId, long revision, long seq) {
    }

    public record CommitResponse(long n, String token, long seq, List<Written> entries) {
    }

    /** One entry in conflict: its current state, for the device's field-by-field merge. */
    public record Conflict(UUID fileId, long revision, String meta, String objectId, boolean deleted) {
    }

    public record ChangeEntry(UUID fileId, long revision, long commitN, long seq, String meta, String objectId,
            boolean deleted, Long encryptedSize) {
    }

    public record ChangeCommit(long n, long epoch, String prevToken, String token, String body, UUID grantId) {
    }

    public record Changes(List<ChangeEntry> entries, List<ChangeCommit> commits, long seq, boolean more, long headN,
            String headToken) {
    }

    /** PUT /devices/self/status: disk encryption and system of the calling device (BACKUP-SPEC.md §7.7). */
    public record DeviceStatus(@NotNull @jakarta.validation.constraints.Pattern(regexp = "ON|OFF|UNKNOWN") String diskEncryption,
            @jakarta.validation.constraints.Pattern(regexp = "windows|macos|linux") String os) {
    }

    // ---------- bytes on the wire

    /** A destructive operation asked by a device, waiting for the lawyer's confirmation on the site. */
    public record Confirmation(UUID id, String kind, String status, Instant expiresAt) {
    }

    /** A quarantined mass destruction: what a device needs to restore the previous state of each entry. */
    public record QuarantineState(long n, String decision, List<QuarantinedEntry> entries) {
    }

    /** prevMeta is the previous metadata, sealed with the AAD of (fileId, prevRevision, prevCommitN, prevEpoch). */
    public record QuarantinedEntry(UUID fileId, long revision, Long prevRevision, Long prevCommitN, Long prevEpoch,
            String prevMeta, String prevObjectId, Boolean prevDeleted) {
    }

    public record QuarantineDone(@NotNull Long n) {
    }

    /**
     * The account page (session): what waits for the lawyer. `purgeAfter`: after the subscription ended, when the
     * backups will be erased (backup.retention-after-end), null otherwise.
     */
    public record AccountBackup(boolean mirror, List<Confirmation> confirmations, Quarantined quarantine,
            BackupOverview.VaultView vault, List<BackupOverview.DeviceView> devices, List<BackupOverview.UsagePoint> usage,
            List<BackupOverview.EventLine> events, List<BackupOverview.PairingLine> pairings, Instant purgeAfter) {
    }

    public record Quarantined(long n, String decision, int files, Instant since) {
    }

    public static String b64(byte[] bytes) {
        return bytes == null ? null : Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Decodes a base64url field; refuses padding-free garbage with a 400 naming the field. */
    public static byte[] bytes(String field, String value, int maxLength) {
        if (value == null) {
            throw fr.alex_app.api.common.ApiException.validation(field, "REQUIRED", field + " is required.");
        }
        byte[] out;
        try {
            out = Base64.getUrlDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            throw fr.alex_app.api.common.ApiException.validation(field, "NOT_BASE64URL", field + " must be base64url.");
        }
        if (out.length == 0 || out.length > maxLength) {
            throw fr.alex_app.api.common.ApiException.validation(field, "BAD_LENGTH", field + " has a wrong length.");
        }
        return out;
    }

    public static byte[] uuidBytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    public static UUID uuidOf(byte[] b) {
        ByteBuffer buf = ByteBuffer.wrap(b);
        return new UUID(buf.getLong(), buf.getLong());
    }
}
