package fr.alex_app.api.backup;

import fr.alex_app.api.backup.BackupDtos.DeviceEvent;
import fr.alex_app.api.mail.Outbox.Template;
import fr.alex_app.api.backup.BackupDtos.RotatedDevice;
import fr.alex_app.api.backup.BackupDtos.RotateRequest;
import fr.alex_app.api.backup.BackupDtos.Reencryption;
import fr.alex_app.api.backup.BackupDtos.BackupDevice;
import java.util.stream.Collectors;
import java.util.Set;
import java.util.Base64;
import java.time.Duration;
import java.sql.Timestamp;
import java.sql.SQLException;
import java.sql.ResultSet;
import static fr.alex_app.api.backup.BackupDtos.b64;
import static fr.alex_app.api.backup.BackupDtos.bytes;
import static fr.alex_app.api.backup.BackupDtos.uuidBytes;
import static fr.alex_app.api.backup.BackupDtos.uuidOf;
import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.backup.BackupDtos.ClientVersions;
import fr.alex_app.api.backup.BackupDtos.CreateVaultRequest;
import fr.alex_app.api.backup.BackupDtos.DeviceKey;
import fr.alex_app.api.backup.BackupDtos.Head;
import fr.alex_app.api.backup.BackupDtos.Keyring;
import fr.alex_app.api.backup.BackupDtos.PutDeviceRequest;
import fr.alex_app.api.backup.BackupDtos.Usage;
import fr.alex_app.api.backup.BackupDtos.Vault;
import fr.alex_app.api.backup.auth.BackupPrincipal;
import fr.alex_app.api.backup.crypto.CommitBody;
import fr.alex_app.api.backup.crypto.KeyringHeader;
import fr.alex_app.api.common.ApiException;

/**
 * The account's mirror, its keyring and its usage (BACKUP-SPEC.md §4 and §5). Every method binds its transaction to
 * the caller's account first ({@link BackupRls}): a query can only see that account's rows.
 *
 * The server cannot check a keyring tag (it never has the key): it stores what devices certify, and only refuses a
 * header that does not describe the vault, epoch, recovery key and device keys stored next to it.
 */
@Service
public class VaultService {

    private static final int KEY = 65;
    private static final int ENVELOPE_MAX = 256;
    private static final int HEADER_MAX = 64 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();
    static final Duration REENCRYPT = Duration.ofDays(30);

    private record Row(UUID vaultId, byte[] labelCiphertext, long epoch, byte[] recoveryPub, long seq, long headN,
            byte[] headToken, boolean rotationRequired, int formatVersion, Instant restoredAt, String displayLabel,
            Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final BackupProperties properties;
    private final Clock clock;

    private final BackupAlerts alerts;

    public VaultService(JdbcClient jdbc, BackupRls rls, BackupProperties properties, Clock clock, BackupAlerts alerts) {
        this.alerts = alerts;
        this.jdbc = jdbc;
        this.rls = rls;
        this.properties = properties;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- GET /head, GET /vault, GET /usage

    /**
     * The light poll: one row, no usage, no keyring. A device compares headN and headToken with the head it verified
     * (moved on: pull; moved back or another token: rollback), and sees a pending rotation or a newer format.
     */
    @Transactional(readOnly = true)
    public Head head(BackupPrincipal who) {
        rls.bind(who.userId());
        Row v = require(who);
        return new Head(v.headN(), b64(v.headToken()), v.seq(), v.epoch(), v.rotationRequired(), v.formatVersion());
    }

    @Transactional(readOnly = true)
    public Vault vault(BackupPrincipal who) {
        rls.bind(who.userId());
        Row v = require(who);
        ClientVersions client = new ClientVersions(properties.minClientVersion(), properties.nextMinClientVersion(),
                properties.nextMinClientVersionAt(), properties.recommendedClientVersion());
        return new Vault(v.vaultId(), b64(v.labelCiphertext()), v.epoch(), b64(v.recoveryPub()), v.seq(), v.headN(),
                b64(v.headToken()), v.rotationRequired(), v.formatVersion(), properties.allowedFormat(), v.restoredAt(),
                v.displayLabel(), v.createdAt(), usage(who.userId()), client, reencryption(who.userId(), v.epoch()));
    }

    @Transactional(readOnly = true)
    public Usage usage(BackupPrincipal who) {
        rls.bind(who.userId());
        return usage(who.userId());
    }

    private Usage usage(UUID userId) {
        long quota = jdbc.sql("SELECT backup_quota_bytes FROM app_user WHERE id = :user").param("user", userId)
                .query(Long.class).single();
        return jdbc.sql("SELECT stored_bytes, reserved_bytes FROM backup_usage WHERE user_id = :user")
                .param("user", userId)
                .query((rs, n) -> new Usage(quota, rs.getLong("stored_bytes"), rs.getLong("reserved_bytes")))
                .optional().orElse(new Usage(quota, 0, 0));
    }

    // ---------------------------------------------------------------- PUT /vault

    @Transactional
    public Vault create(BackupPrincipal who, CreateVaultRequest req) {
        rls.bind(who.userId());
        if (find(who.userId()) != null) {
            throw new ApiException(HttpStatus.CONFLICT, "VAULT_EXISTS",
                    "This account already has a mirror: join it, or replace it from the site.");
        }
        checkNew(who, req);
        byte[] recoveryPub = publicKey("recoveryPub", req.recoveryPub());
        byte[] header = bytes("keyring.header", req.keyring().header(), HEADER_MAX);
        byte[] tag = tag("keyring.tag", req.keyring().tag());
        byte[] envRec = bytes("keyring.envRec", req.keyring().envRec(), ENVELOPE_MAX);
        byte[] devicePub = publicKey("device.devicePub", req.device().devicePub());
        byte[] envDev = bytes("device.envDev", req.device().envDev(), ENVELOPE_MAX);
        byte[] label = req.labelCiphertext() == null ? null : bytes("labelCiphertext", req.labelCiphertext(), 1024);
        checkHeader(header, req.vaultId(), 0, recoveryPub, List.of(new DeviceKey(who.grantId(), b64(devicePub))));

        Instant now = clock.instant();
        jdbc.sql("""
                INSERT INTO backup_vault (user_id, vault_id, storage_prefix, label_ciphertext, recovery_pub, created_at)
                VALUES (:user, :vault, :prefix, :label, :rec, :now)""")
                .param("user", who.userId()).param("vault", req.vaultId()).param("prefix", newPrefix())
                .param("label", label).param("rec", recoveryPub).param("now", ts(now)).update();
        jdbc.sql("INSERT INTO backup_keyring (user_id, epoch, header, tag, env_rec, created_at) VALUES (:user, 0, :h, :t, :e, :now)")
                .param("user", who.userId()).param("h", header).param("t", tag).param("e", envRec).param("now", ts(now))
                .update();
        upsertDeviceKey(who.userId(), 0, who.grantId(), devicePub, envDev);
        jdbc.sql("INSERT INTO backup_usage (user_id) VALUES (:user) ON CONFLICT (user_id) DO NOTHING")
                .param("user", who.userId()).update();
        touchDevice(who, now);
        jdbc.sql("INSERT INTO backup_event (user_id, kind, grant_id, created_at) VALUES (:user, 'VAULT_CREATED', :grant, :now)")
                .param("user", who.userId()).param("grant", who.grantId()).param("now", ts(now)).update();
        return vault(who);
    }

    /** Checks a new mirror (keys, keyring header bound to its ids and the creating device) without creating it. */
    public void checkNew(BackupPrincipal who, CreateVaultRequest req) {
        byte[] recoveryPub = publicKey("recoveryPub", req.recoveryPub());
        bytes("keyring.header", req.keyring().header(), HEADER_MAX);
        tag("keyring.tag", req.keyring().tag());
        bytes("keyring.envRec", req.keyring().envRec(), ENVELOPE_MAX);
        byte[] devicePub = publicKey("device.devicePub", req.device().devicePub());
        bytes("device.envDev", req.device().envDev(), ENVELOPE_MAX);
        checkHeader(bytes("keyring.header", req.keyring().header(), HEADER_MAX), req.vaultId(), 0, recoveryPub,
                List.of(new DeviceKey(who.grantId(), b64(devicePub))));
    }

    // ---------------------------------------------------------------- GET /keyring

    @Transactional(readOnly = true)
    public Keyring keyring(BackupPrincipal who, Long epoch) {
        rls.bind(who.userId());
        Row v = require(who);
        long e = epoch == null ? v.epoch() : epoch;
        if (e < 0 || e > v.epoch()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NO_EPOCH", "No keyring for this epoch.");
        }
        return jdbc.sql("SELECT header, tag, env_rec, prev_key FROM backup_keyring WHERE user_id = :user AND epoch = :e")
                .param("user", who.userId()).param("e", e)
                .query((rs, n) -> new Keyring(e, b64(rs.getBytes("header")), b64(rs.getBytes("tag")),
                        b64(rs.getBytes("env_rec")), b64(rs.getBytes("prev_key")), deviceKeys(who.userId(), e),
                        envelope(who, e)))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_EPOCH", "No keyring for this epoch."));
    }

    private List<DeviceKey> deviceKeys(UUID userId, long epoch) {
        return jdbc.sql("SELECT grant_id, device_pub FROM backup_device_key WHERE user_id = :user AND epoch = :e ORDER BY grant_id")
                .param("user", userId).param("e", epoch)
                .query((rs, n) -> new DeviceKey(rs.getObject("grant_id", UUID.class), b64(rs.getBytes("device_pub"))))
                .list();
    }

    private String envelope(BackupPrincipal who, long epoch) {
        return jdbc.sql("SELECT env_dev FROM backup_device_key WHERE user_id = :user AND epoch = :e AND grant_id = :grant")
                .param("user", who.userId()).param("e", epoch).param("grant", who.grantId())
                .query((rs, n) -> b64(rs.getBytes("env_dev"))).optional().orElse(null);
    }

    // ---------------------------------------------------------------- PUT /keyring/{epoch}/devices/{grantId}

    /**
     * Adds or renews a device's key at the current epoch: by a device that holds the epoch's key (after pairing),
     * or by the device itself (after opening the recovery envelope with the recovery phrase).
     */
    @Transactional
    public Keyring putDevice(BackupPrincipal who, long epoch, UUID grantId, PutDeviceRequest req) {
        rls.bind(who.userId());
        Row v = require(who);
        if (epoch != v.epoch()) {
            throw new ApiException(HttpStatus.CONFLICT, "EPOCH_CHANGED", "The current epoch is " + v.epoch() + ".");
        }
        if (!liveDesktopGrant(who.userId(), grantId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_DEVICE", "No such device on this account.");
        }
        if (!grantId.equals(who.grantId()) && envelope(who, epoch) == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_A_KEY_HOLDER",
                    "Only a device that holds this epoch's key, or the device itself, can add its key.");
        }
        byte[] header = bytes("header", req.header(), HEADER_MAX);
        byte[] tag = tag("tag", req.tag());
        byte[] devicePub = publicKey("devicePub", req.devicePub());
        byte[] envDev = bytes("envDev", req.envDev(), ENVELOPE_MAX);
        List<DeviceKey> after = new java.util.ArrayList<>(deviceKeys(who.userId(), epoch).stream()
                .filter(d -> !d.grantId().equals(grantId)).toList());
        after.add(new DeviceKey(grantId, b64(devicePub)));
        checkHeader(header, v.vaultId(), epoch, v.recoveryPub(), after);

        jdbc.sql("UPDATE backup_keyring SET header = :h, tag = :t WHERE user_id = :user AND epoch = :e")
                .param("h", header).param("t", tag).param("user", who.userId()).param("e", epoch).update();
        upsertDeviceKey(who.userId(), epoch, grantId, devicePub, envDev);
        touchDevice(who, clock.instant());
        return keyring(who, epoch);
    }

    // ---------------------------------------------------------------- PUT /keyring/{epoch} (rotation)

    /**
     * A new epoch (BACKUP-CRYPTO.md §8.3), by a device holding the current one: the header must name exactly the
     * remaining devices (those of the current epoch whose grant is still live) with their certified keys. Writes
     * resume at the new epoch; the objects of older epochs are re-encrypted by the devices within 30 days.
     */
    @Transactional
    public Keyring rotate(BackupPrincipal who, long epoch, RotateRequest req) {
        rls.bind(who.userId());
        jdbc.sql("SELECT 1 FROM backup_vault WHERE user_id = :user FOR UPDATE").param("user", who.userId()).query(Integer.class).optional();
        Row v = require(who);
        if (epoch != v.epoch() + 1) {
            throw new ApiException(HttpStatus.CONFLICT, "EPOCH_CHANGED", "The next epoch is " + (v.epoch() + 1) + ".");
        }
        if (envelope(who, v.epoch()) == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_A_KEY_HOLDER", "Only a device holding the current key can rotate it.");
        }
        List<DeviceKey> remaining = deviceKeys(who.userId(), v.epoch()).stream().filter(d -> liveDesktopGrant(who.userId(), d.grantId())).toList();
        Set<UUID> wrapped = req.devices().stream().map(RotatedDevice::grantId).collect(Collectors.toSet());
        Set<UUID> expected = remaining.stream().map(DeviceKey::grantId).collect(Collectors.toSet());
        if (!wrapped.equals(expected) || wrapped.size() != req.devices().size()) {
            throw ApiException.validation("devices", "DEVICES_MISMATCH", "Wrap the new key for exactly the remaining devices.");
        }
        byte[] header = bytes("header", req.header(), HEADER_MAX);
        byte[] tag = tag("tag", req.tag());
        byte[] envRec = bytes("envRec", req.envRec(), ENVELOPE_MAX);
        byte[] prevKey = bytes("prevKey", req.prevKey(), ENVELOPE_MAX);
        checkHeader(header, v.vaultId(), epoch, v.recoveryPub(), remaining);
        Instant now = clock.instant();
        jdbc.sql("INSERT INTO backup_keyring (user_id, epoch, header, tag, env_rec, prev_key, created_at) VALUES (:user, :e, :h, :t, :r, :p, :now)")
                .param("user", who.userId()).param("e", epoch).param("h", header).param("t", tag).param("r", envRec)
                .param("p", prevKey).param("now", ts(now)).update();
        for (RotatedDevice d : req.devices()) {
            String pub = remaining.stream().filter(x -> x.grantId().equals(d.grantId())).findFirst().orElseThrow().devicePub();
            upsertDeviceKey(who.userId(), epoch, d.grantId(), Base64.getUrlDecoder().decode(pub), bytes("devices.envDev", d.envDev(), ENVELOPE_MAX));
        }
        jdbc.sql("UPDATE backup_vault SET epoch = :e, rotation_required = false, reencrypt_before = :before WHERE user_id = :user")
                .param("e", epoch).param("before", ts(now.plus(REENCRYPT))).param("user", who.userId()).update();
        jdbc.sql("INSERT INTO backup_event (user_id, kind, grant_id, detail, created_at) VALUES (:user, 'ROTATION', :grant, CAST(:d AS jsonb), :now)")
                .param("user", who.userId()).param("grant", who.grantId()).param("d", "{\"epoch\":" + epoch + "}").param("now", ts(now)).update();
        touchDevice(who, now);
        return keyring(who, epoch);
    }

    private Reencryption reencryption(UUID userId, long epoch) {
        long old = jdbc.sql("SELECT count(*) FROM backup_object WHERE user_id = :user AND epoch < :e AND status = 'AVAILABLE'")
                .param("user", userId).param("e", epoch).query(Long.class).single();
        Instant before = jdbc.sql("SELECT reencrypt_before FROM backup_vault WHERE user_id = :user").param("user", userId)
                .query((rs, n) -> java.util.Optional.ofNullable(instant(rs, "reencrypt_before"))).single().orElse(null);
        return new Reencryption(old, before);
    }

    // ---------------------------------------------------------------- GET /devices

    /** The account's live desktop devices allowed to back up, and whether each holds the current key. */
    @Transactional(readOnly = true)
    public List<BackupDevice> devices(BackupPrincipal who) {
        rls.bind(who.userId());
        Row v = require(who);
        return jdbc.sql("""
                SELECT g.id, g.device_name, g.last_used_at, d.os, d.disk_encryption, d.client_version, d.last_push_at, d.last_pull_at,
                    EXISTS (SELECT 1 FROM backup_device_key k WHERE k.user_id = :user AND k.epoch = :e AND k.grant_id = g.id) AS holds
                FROM oauth_grant g LEFT JOIN backup_device d ON d.user_id = g.user_id AND d.grant_id = g.id
                WHERE g.user_id = :user AND g.client_id = 'eactes-desktop' AND g.revoked_at IS NULL AND g.expires_at > :now
                    AND :resource = ANY (g.resources)
                ORDER BY g.last_used_at DESC NULLS LAST""")
                .param("user", who.userId()).param("e", v.epoch()).param("now", ts(clock.instant()))
                .param("resource", "https://api.e-actes.app/backup")
                .query((rs, n) -> new BackupDevice(rs.getObject("id", UUID.class), rs.getString("device_name"),
                        rs.getObject("id", UUID.class).equals(who.grantId()), rs.getBoolean("holds"), rs.getString("os"),
                        rs.getString("disk_encryption"), rs.getString("client_version"), instant(rs, "last_push_at"),
                        instant(rs, "last_pull_at"), instant(rs, "last_used_at")))
                .list();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    /** The revoked device erased its vault, as asked at its revocation. */
    @Transactional
    public void wiped(BackupPrincipal who) {
        rls.bind(who.userId());
        if (jdbc.sql("UPDATE oauth_grant SET wipe_requested = false WHERE id = :grant AND user_id = :user AND wipe_requested")
                .param("grant", who.grantId()).param("user", who.userId()).update() > 0) {
            jdbc.sql("INSERT INTO backup_event (user_id, kind, grant_id, created_at) VALUES (:user, 'WIPE_DONE', :grant, :now)")
                    .param("user", who.userId()).param("grant", who.grantId()).param("now", ts(clock.instant())).update();
        }
    }

    // ---------------------------------------------------------------- POST /events, PUT /vault/label

    /** What a device saw and the lawyer must know (BACKUP-SPEC.md §6.1): a rollback, a mass deletion it confirmed. */
    @Transactional
    public void reported(BackupPrincipal who, DeviceEvent e) {
        rls.bind(who.userId());
        require(who);
        Instant now = clock.instant();
        String detail = e.files() == null ? null : "{\"files\":" + e.files() + "}";
        jdbc.sql("INSERT INTO backup_event (user_id, kind, grant_id, detail, created_at) VALUES (:user, :kind, :grant, CAST(:d AS jsonb), :now)")
                .param("user", who.userId()).param("kind", e.kind()).param("grant", who.grantId()).param("d", detail).param("now", ts(now)).update();
        alerts.send(who.userId(), "ROLLBACK_DETECTED".equals(e.kind()) ? Template.BACKUP_ROLLBACK : Template.BACKUP_MASS_DELETE, now);
    }

    /** The display label, in clear (the vault's name is encrypted): shown on the site; null removes it. */
    @Transactional
    public void label(BackupPrincipal who, String label) {
        rls.bind(who.userId());
        require(who);
        String clean = label == null ? null : label.strip();
        if (clean != null && (clean.isEmpty() || clean.length() > 64 || clean.chars().anyMatch(Character::isISOControl))) {
            throw ApiException.validation("displayLabel", "INVALID", "1 to 64 printable characters.");
        }
        jdbc.sql("UPDATE backup_vault SET display_label = :l WHERE user_id = :user").param("l", clean).param("user", who.userId()).update();
    }

    // ---------------------------------------------------------------- PUT /devices/self/status

    /** The calling device declares its disk encryption and system (BACKUP-SPEC.md §7.7), shown on the account page. */
    @Transactional
    public void deviceStatus(BackupPrincipal who, BackupDtos.DeviceStatus status) {
        rls.bind(who.userId());
        require(who);
        jdbc.sql("""
                INSERT INTO backup_device (user_id, grant_id, disk_encryption, os, client_version, status_at)
                VALUES (:user, :grant, :disk, :os, :v, :now)
                ON CONFLICT (user_id, grant_id) DO UPDATE SET disk_encryption = :disk, os = :os, client_version = :v,
                    status_at = :now""")
                .param("user", who.userId()).param("grant", who.grantId()).param("disk", status.diskEncryption())
                .param("os", status.os()).param("v", who.client().version()).param("now", ts(clock.instant())).update();
    }

    /** Does the calling device hold the current epoch's key (an envelope in the keyring)? */
    boolean holdsCurrentKey(BackupPrincipal who) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM backup_device_key k JOIN backup_vault v ON v.user_id = k.user_id AND v.epoch = k.epoch
                WHERE k.user_id = :user AND k.grant_id = :grant)""")
                .param("user", who.userId()).param("grant", who.grantId()).query(Boolean.class).single();
    }

    // ---------------------------------------------------------------- helpers

    private Row find(UUID userId) {
        return jdbc.sql("""
                SELECT vault_id, label_ciphertext, epoch, recovery_pub, seq, head_n, head_token, rotation_required,
                       format_version, restored_at, display_label, created_at
                FROM backup_vault WHERE user_id = :user""")
                .param("user", userId)
                .query((rs, n) -> new Row(rs.getObject("vault_id", UUID.class), rs.getBytes("label_ciphertext"),
                        rs.getLong("epoch"), rs.getBytes("recovery_pub"), rs.getLong("seq"), rs.getLong("head_n"),
                        rs.getBytes("head_token"), rs.getBoolean("rotation_required"), rs.getInt("format_version"),
                        instant(rs, "restored_at"), rs.getString("display_label"), instant(rs, "created_at")))
                .optional().orElse(null);
    }

    /** The mirror, readable by this plugin: 404 NO_VAULT, or 409 FORMAT_UNSUPPORTED (BACKUP-SPEC.md §5.1). */
    private Row require(BackupPrincipal who) {
        Row v = find(who.userId());
        if (v == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NO_VAULT", "This account has no mirror yet.");
        }
        if (v.formatVersion() > who.client().maxFormat()) {
            throw new ApiException(HttpStatus.CONFLICT, "FORMAT_UNSUPPORTED",
                    "Another device writes a newer format: update the e-actes plugin on this device.");
        }
        return v;
    }

    private boolean liveDesktopGrant(UUID userId, UUID grantId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM oauth_grant WHERE id = :grant AND user_id = :user
                    AND client_id = 'eactes-desktop' AND revoked_at IS NULL AND expires_at > :now)""")
                .param("grant", grantId).param("user", userId).param("now", ts(clock.instant()))
                .query(Boolean.class).single();
    }

    private void upsertDeviceKey(UUID userId, long epoch, UUID grantId, byte[] pub, byte[] env) {
        jdbc.sql("""
                INSERT INTO backup_device_key (user_id, epoch, grant_id, device_pub, env_dev)
                VALUES (:user, :e, :grant, :pub, :env)
                ON CONFLICT (user_id, epoch, grant_id) DO UPDATE SET device_pub = :pub, env_dev = :env""")
                .param("user", userId).param("e", epoch).param("grant", grantId).param("pub", pub).param("env", env)
                .update();
    }

    private void touchDevice(BackupPrincipal who, Instant now) {
        jdbc.sql("""
                INSERT INTO backup_device (user_id, grant_id, client_version, status_at) VALUES (:user, :grant, :v, :now)
                ON CONFLICT (user_id, grant_id) DO UPDATE SET client_version = :v""")
                .param("user", who.userId()).param("grant", who.grantId()).param("v", who.client().version())
                .param("now", ts(now)).update();
    }

    /** The stored header must describe this vault, epoch, recovery key and exactly these device keys. */
    static void checkHeader(byte[] header, UUID vaultId, long epoch, byte[] recoveryPub, List<DeviceKey> devices) {
        KeyringHeader h;
        try {
            h = KeyringHeader.parse(header);
        } catch (IllegalArgumentException e) {
            throw mismatch(e.getMessage());
        }
        if (!Arrays.equals(h.vaultId(), uuidBytes(vaultId)) || h.epoch() != epoch
                || !Arrays.equals(h.recoveryPubSha256(), CommitBody.sha256(recoveryPub))) {
            throw mismatch("vault, epoch or recovery key");
        }
        List<String> expected = devices.stream()
                .map(d -> d.grantId() + ":" + HexFormat.of().formatHex(CommitBody.sha256(bytes("devicePub", d.devicePub(), KEY))))
                .sorted().toList();
        List<String> listed = h.devices().stream()
                .map(d -> uuidOf(d.deviceId()) + ":" + HexFormat.of().formatHex(d.devicePubSha256())).sorted().toList();
        if (!expected.equals(listed)) {
            throw mismatch("device keys");
        }
    }

    private static ApiException mismatch(String what) {
        return new ApiException(HttpStatus.BAD_REQUEST, "KEYRING_MISMATCH",
                "The keyring header does not match the stored " + what + ".");
    }

    private static byte[] publicKey(String field, String value) {
        byte[] b = bytes(field, value, KEY);
        if (b.length != KEY || b[0] != 4) {
            throw ApiException.validation(field, "BAD_PUBLIC_KEY", field + " must be an uncompressed P-256 key.");
        }
        return b;
    }

    private static byte[] tag(String field, String value) {
        byte[] b = bytes(field, value, 32);
        if (b.length != 32) {
            throw ApiException.validation(field, "BAD_LENGTH", field + " must be 32 bytes.");
        }
        return b;
    }

    private static String newPrefix() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
