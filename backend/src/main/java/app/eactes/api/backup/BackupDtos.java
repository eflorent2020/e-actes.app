package app.eactes.api.backup;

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

    public record ClientVersions(String minClientVersion, String nextMinClientVersion, Instant nextMinClientVersionAt,
            String recommendedClientVersion) {
    }

    public record Vault(UUID vaultId, String labelCiphertext, long epoch, String recoveryPub, long seq, long headN,
            String headToken, boolean rotationRequired, int formatVersion, int allowedFormat, Instant restoredAt,
            String displayLabel, Instant createdAt, Usage usage, ClientVersions client) {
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

    // ---------- bytes on the wire

    public static String b64(byte[] bytes) {
        return bytes == null ? null : Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Decodes a base64url field; refuses padding-free garbage with a 400 naming the field. */
    public static byte[] bytes(String field, String value, int maxLength) {
        if (value == null) {
            throw app.eactes.api.common.ApiException.validation(field, "REQUIRED", field + " is required.");
        }
        byte[] out;
        try {
            out = Base64.getUrlDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            throw app.eactes.api.common.ApiException.validation(field, "NOT_BASE64URL", field + " must be base64url.");
        }
        if (out.length == 0 || out.length > maxLength) {
            throw app.eactes.api.common.ApiException.validation(field, "BAD_LENGTH", field + " has a wrong length.");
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
