package fr.alex_app.api.backup;

import static fr.alex_app.api.backup.BackupDtos.b64;
import static fr.alex_app.api.backup.BackupDtos.bytes;
import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.backup.BackupDtos.Keyring;
import fr.alex_app.api.backup.BackupDtos.PutDeviceRequest;
import fr.alex_app.api.backup.auth.BackupPrincipal;
import fr.alex_app.api.common.ApiException;

/**
 * Pairing a new device (plugin's BACKUP-CRYPTO.md §8.2), 10 minutes:
 * <ol>
 * <li>the new device asks (POST /pairing: request id, its public key) → PENDING;</li>
 * <li>an authorized device (one that holds the current epoch's key) accepts it and shows a one-time code → ACCEPTED,
 * or refuses → REFUSED;</li>
 * <li>the new device sends the tag computed with the code the lawyer typed (PUT /pairing/{id}/tag) → CODE_SENT;</li>
 * <li>the authorized device checks the tag, certifies the key in the keyring and wraps the epoch's key for it
 * (POST /pairing/{id}:approve) → APPROVED; a wrong tag → it refuses.</li>
 * </ol>
 * The code never reaches the server: it only sees the public key and the tag, so it cannot slip its own key in.
 */
@Service
public class PairingService {

    static final Duration LIFETIME = Duration.ofMinutes(10);

    /** A pairing request as devices see it. */
    public record Pairing(UUID requestId, UUID grantId, String deviceName, String devicePub, String tag, String status,
            Instant expiresAt) {
    }

    public record PairingRequest(UUID requestId, String devicePub) {
    }

    public record TagRequest(String tag) {
    }

    public record ApproveRequest(String header, String tag, String envDev) {
    }

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final VaultService vaults;
    private final Clock clock;

    public PairingService(JdbcClient jdbc, BackupRls rls, VaultService vaults, Clock clock) {
        this.jdbc = jdbc;
        this.rls = rls;
        this.vaults = vaults;
        this.clock = clock;
    }

    /** The new device asks to join; a previous request of the same device is replaced. */
    @Transactional
    public Pairing request(BackupPrincipal who, PairingRequest req) {
        rls.bind(who.userId());
        requireVault(who);
        if (req.requestId() == null) {
            throw ApiException.validation("requestId", "REQUIRED", "requestId is required.");
        }
        byte[] pub = bytes("devicePub", req.devicePub(), 65);
        if (pub.length != 65 || pub[0] != 4) {
            throw ApiException.validation("devicePub", "BAD_PUBLIC_KEY", "devicePub must be an uncompressed P-256 key.");
        }
        Instant now = clock.instant();
        jdbc.sql("DELETE FROM backup_pairing WHERE user_id = :user AND grant_id = :grant AND status NOT IN ('APPROVED')")
                .param("user", who.userId()).param("grant", who.grantId()).update();
        jdbc.sql("""
                INSERT INTO backup_pairing (user_id, request_id, grant_id, device_pub, status, expires_at, created_at)
                VALUES (:user, :id, :grant, :pub, 'PENDING', :expires, :now)""")
                .param("user", who.userId()).param("id", req.requestId()).param("grant", who.grantId()).param("pub", pub)
                .param("expires", ts(now.plus(LIFETIME))).param("now", ts(now)).update();
        return find(who, req.requestId());
    }

    /** Requests an authorized device can act on (not expired, not settled). */
    @Transactional
    public List<Pairing> open(BackupPrincipal who) {
        rls.bind(who.userId());
        expire(who);
        if (!vaults.holdsCurrentKey(who)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_A_KEY_HOLDER", "Only an authorized device of this account can do this.");
        }
        return jdbc.sql(SELECT + " WHERE p.user_id = :user AND p.status IN ('PENDING', 'ACCEPTED', 'CODE_SENT') ORDER BY p.created_at")
                .param("user", who.userId()).query(PairingService::map).list();
    }

    /** The new device follows its own request; an authorized device may read any. */
    @Transactional
    public Pairing get(BackupPrincipal who, UUID requestId) {
        rls.bind(who.userId());
        expire(who);
        Pairing p = find(who, requestId);
        if (!p.grantId().equals(who.grantId()) && !vaults.holdsCurrentKey(who)) {
            throw notFound();
        }
        return p;
    }

    @Transactional
    public Pairing accept(BackupPrincipal who, UUID requestId) {
        return move(who, requestId, "PENDING", "ACCEPTED");
    }

    @Transactional
    public Pairing refuse(BackupPrincipal who, UUID requestId) {
        rls.bind(who.userId());
        expire(who);
        Pairing p = holderView(who, requestId);
        if (!List.of("PENDING", "ACCEPTED", "CODE_SENT").contains(p.status())) {
            throw state(p);
        }
        setStatus(who, requestId, "REFUSED");
        return find(who, requestId);
    }

    /** The new device sends the tag computed with the code typed by the lawyer. */
    @Transactional
    public Pairing tag(BackupPrincipal who, UUID requestId, TagRequest req) {
        rls.bind(who.userId());
        expire(who);
        Pairing p = find(who, requestId);
        if (!p.grantId().equals(who.grantId())) {
            throw notFound();
        }
        if (!"ACCEPTED".equals(p.status())) {
            throw state(p);
        }
        byte[] tag = bytes("tag", req.tag(), 32);
        if (tag.length != 32) {
            throw ApiException.validation("tag", "BAD_LENGTH", "tag must be 32 bytes.");
        }
        jdbc.sql("UPDATE backup_pairing SET tag = :tag, status = 'CODE_SENT' WHERE user_id = :user AND request_id = :id")
                .param("tag", tag).param("user", who.userId()).param("id", requestId).update();
        return find(who, requestId);
    }

    /**
     * The authorized device checked the tag: the new device's key goes into the keyring (header and tag recomputed by
     * the authorized device), with its envelope of the epoch's key.
     */
    @Transactional
    public Keyring approve(BackupPrincipal who, UUID requestId, ApproveRequest req) {
        rls.bind(who.userId());
        expire(who);
        Pairing p = holderView(who, requestId);
        if (!"CODE_SENT".equals(p.status())) {
            throw state(p);
        }
        long epoch = jdbc.sql("SELECT epoch FROM backup_vault WHERE user_id = :user").param("user", who.userId())
                .query(Long.class).single();
        Keyring k = vaults.putDevice(who, epoch, p.grantId(), new PutDeviceRequest(req.header(), req.tag(), p.devicePub(), req.envDev()));
        setStatus(who, requestId, "APPROVED");
        return k;
    }

    // ---------------------------------------------------------------- helpers

    private static final String SELECT = """
            SELECT p.request_id, p.grant_id, g.device_name, p.device_pub, p.tag, p.status, p.expires_at
            FROM backup_pairing p JOIN oauth_grant g ON g.id = p.grant_id""";

    private static Pairing map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Pairing(rs.getObject("request_id", UUID.class), rs.getObject("grant_id", UUID.class),
                rs.getString("device_name"), b64(rs.getBytes("device_pub")), b64(rs.getBytes("tag")), rs.getString("status"),
                instant(rs, "expires_at"));
    }

    private Pairing find(BackupPrincipal who, UUID requestId) {
        return jdbc.sql(SELECT + " WHERE p.user_id = :user AND p.request_id = :id").param("user", who.userId())
                .param("id", requestId).query(PairingService::map).optional().orElseThrow(PairingService::notFound);
    }

    /** A request seen by a device that holds the current epoch's key (and is not the requester). */
    private Pairing holderView(BackupPrincipal who, UUID requestId) {
        Pairing p = find(who, requestId);
        if (p.grantId().equals(who.grantId()) || !vaults.holdsCurrentKey(who)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_A_KEY_HOLDER", "Only an authorized device of this account can do this.");
        }
        return p;
    }

    private Pairing move(BackupPrincipal who, UUID requestId, String from, String to) {
        rls.bind(who.userId());
        expire(who);
        Pairing p = holderView(who, requestId);
        if (!from.equals(p.status())) {
            throw state(p);
        }
        setStatus(who, requestId, to);
        return find(who, requestId);
    }

    private void setStatus(BackupPrincipal who, UUID requestId, String status) {
        jdbc.sql("UPDATE backup_pairing SET status = :s WHERE user_id = :user AND request_id = :id")
                .param("s", status).param("user", who.userId()).param("id", requestId).update();
    }

    private void expire(BackupPrincipal who) {
        jdbc.sql("""
                UPDATE backup_pairing SET status = 'EXPIRED' WHERE user_id = :user AND expires_at <= :now
                AND status IN ('PENDING', 'ACCEPTED', 'CODE_SENT')""")
                .param("user", who.userId()).param("now", ts(clock.instant())).update();
    }

    private void requireVault(BackupPrincipal who) {
        if (!jdbc.sql("SELECT EXISTS (SELECT 1 FROM backup_vault WHERE user_id = :user)").param("user", who.userId())
                .query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NO_VAULT", "This account has no mirror yet.");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NO_PAIRING", "No such pairing request.");
    }

    private static ApiException state(Pairing p) {
        return new ApiException(HttpStatus.CONFLICT, "PAIRING_" + p.status(), "The pairing request is " + p.status() + ".");
    }
}
