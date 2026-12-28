package fr.alex_app.api.security.otp;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** alex.user_otp and alex.user_otp_recovery_code: the administrators' second factor. */
@Repository
public class OtpRepository {

    public enum Status {
        PENDING, ACTIVE
    }

    /** One account's factor; secrets stay encrypted (OtpSecretBox opens them). */
    public record Otp(UUID userId, Status status, byte[] secret, byte[] pendingSecret, Instant pendingExpiresAt,
            long lastUsedStep, int failedCount, Instant failedWindowStart, Instant lockedUntil, Instant createdAt,
            Instant activatedAt, Instant lastUsedAt) {
    }

    public record RecoveryCode(UUID id, String hash) {
    }

    private final JdbcClient jdbc;

    public OtpRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Otp> find(UUID userId) {
        return query("SELECT * FROM user_otp WHERE user_id = :user", userId);
    }

    /** The row, locked until the end of the transaction (verifications of one account are serialized). */
    public Optional<Otp> lock(UUID userId) {
        return query("SELECT * FROM user_otp WHERE user_id = :user FOR UPDATE", userId);
    }

    public boolean active(UUID userId) {
        return jdbc.sql("SELECT count(*) FROM user_otp WHERE user_id = :user AND status = 'ACTIVE'")
                .param("user", userId).query(Integer.class).single() > 0;
    }

    /** A first enrolment (or a pending one restarted): the secret waits for its first code. */
    public void startPending(UUID userId, byte[] secret, String kid, Instant now) {
        jdbc.sql("""
                INSERT INTO user_otp (user_id, status, secret_ciphertext, secret_kid, created_at)
                VALUES (:user, 'PENDING', :secret, :kid, :now)
                ON CONFLICT (user_id) DO UPDATE SET secret_ciphertext = :secret, secret_kid = :kid, created_at = :now,
                    last_used_step = 0, failed_count = 0, failed_window_start = NULL
                WHERE user_otp.status = 'PENDING'""")
                .param("user", userId).param("secret", secret).param("kid", kid).param("now", ts(now)).update();
    }

    /** A new device for an active factor: the old secret keeps working until the new one is confirmed. */
    public void startReplacement(UUID userId, byte[] secret, String kid, Instant expiresAt) {
        jdbc.sql("""
                UPDATE user_otp SET pending_secret_ciphertext = :secret, pending_secret_kid = :kid,
                    pending_expires_at = :expires WHERE user_id = :user AND status = 'ACTIVE'""")
                .param("user", userId).param("secret", secret).param("kid", kid).param("expires", ts(expiresAt))
                .update();
    }

    public void activate(UUID userId, long step, Instant now) {
        jdbc.sql("""
                UPDATE user_otp SET status = 'ACTIVE', activated_at = :now, last_used_step = :step, last_used_at = :now,
                    failed_count = 0, failed_window_start = NULL, locked_until = NULL WHERE user_id = :user""")
                .param("user", userId).param("step", step).param("now", ts(now)).update();
    }

    public void promoteReplacement(UUID userId, long step, Instant now) {
        jdbc.sql("""
                UPDATE user_otp SET secret_ciphertext = pending_secret_ciphertext, secret_kid = pending_secret_kid,
                    pending_secret_ciphertext = NULL, pending_secret_kid = NULL, pending_expires_at = NULL,
                    activated_at = :now, last_used_step = :step, last_used_at = :now, failed_count = 0,
                    failed_window_start = NULL WHERE user_id = :user""")
                .param("user", userId).param("step", step).param("now", ts(now)).update();
    }

    public void cancelPending(UUID userId) {
        jdbc.sql("DELETE FROM user_otp WHERE user_id = :user AND status = 'PENDING'").param("user", userId).update();
        jdbc.sql("""
                UPDATE user_otp SET pending_secret_ciphertext = NULL, pending_secret_kid = NULL, pending_expires_at = NULL
                WHERE user_id = :user""").param("user", userId).update();
    }

    public void recordSuccess(UUID userId, long step, Instant now) {
        jdbc.sql("""
                UPDATE user_otp SET last_used_step = GREATEST(last_used_step, :step), last_used_at = :now,
                    failed_count = 0, failed_window_start = NULL WHERE user_id = :user""")
                .param("user", userId).param("step", step).param("now", ts(now)).update();
    }

    public void recordFailure(UUID userId, int count, Instant windowStart, Instant lockedUntil) {
        jdbc.sql("""
                UPDATE user_otp SET failed_count = :count, failed_window_start = :start, locked_until = :locked
                WHERE user_id = :user""")
                .param("user", userId).param("count", count).param("start", ts(windowStart))
                .param("locked", ts(lockedUntil)).update();
    }

    public void unlock(UUID userId) {
        jdbc.sql("UPDATE user_otp SET failed_count = 0, failed_window_start = NULL, locked_until = NULL WHERE user_id = :user")
                .param("user", userId).update();
    }

    public void delete(UUID userId) {
        jdbc.sql("DELETE FROM user_otp_recovery_code WHERE user_id = :user").param("user", userId).update();
        jdbc.sql("DELETE FROM user_otp WHERE user_id = :user").param("user", userId).update();
    }

    public void replaceRecoveryCodes(UUID userId, List<String> hashes, Instant now) {
        jdbc.sql("DELETE FROM user_otp_recovery_code WHERE user_id = :user").param("user", userId).update();
        for (String hash : hashes) {
            jdbc.sql("INSERT INTO user_otp_recovery_code (user_id, code_hash, created_at) VALUES (:user, :hash, :now)")
                    .param("user", userId).param("hash", hash).param("now", ts(now)).update();
        }
    }

    public List<RecoveryCode> liveRecoveryCodes(UUID userId) {
        return jdbc.sql("SELECT id, code_hash FROM user_otp_recovery_code WHERE user_id = :user AND used_at IS NULL")
                .param("user", userId)
                .query((rs, n) -> new RecoveryCode(rs.getObject("id", UUID.class), rs.getString("code_hash"))).list();
    }

    public int liveRecoveryCodeCount(UUID userId) {
        return jdbc.sql("SELECT count(*) FROM user_otp_recovery_code WHERE user_id = :user AND used_at IS NULL")
                .param("user", userId).query(Integer.class).single();
    }

    public void useRecoveryCode(UUID codeId, Instant now) {
        jdbc.sql("UPDATE user_otp_recovery_code SET used_at = :now WHERE id = :id")
                .param("id", codeId).param("now", ts(now)).update();
    }

    private Optional<Otp> query(String sql, UUID userId) {
        return jdbc.sql(sql).param("user", userId).query((rs, n) -> new Otp(rs.getObject("user_id", UUID.class),
                Status.valueOf(rs.getString("status")), rs.getBytes("secret_ciphertext"),
                rs.getBytes("pending_secret_ciphertext"), instant(rs, "pending_expires_at"),
                rs.getLong("last_used_step"), rs.getInt("failed_count"), instant(rs, "failed_window_start"),
                instant(rs, "locked_until"), instant(rs, "created_at"), instant(rs, "activated_at"),
                instant(rs, "last_used_at"))).optional();
    }
}
