package fr.alex_app.api.security.otp;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.PasswordService;
import fr.alex_app.api.account.SessionRepository;
import fr.alex_app.api.account.UserRepository;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.config.AdminMfaProperties;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;
import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.otp.OtpRepository.Otp;
import fr.alex_app.api.security.otp.OtpRepository.RecoveryCode;

/**
 * The administrators' second factor (CONCEPTION-admin-otp.md): enrolment, verification at login, step-up before a
 * sensitive action, recovery codes, reset by another administrator. Every verification of one account runs on its
 * locked row (one at a time), refuses a replayed step, counts failures and locks the factor after too many.
 */
@Service
public class OtpService {

    static final int RECOVERY_CODES = 10;
    private static final String RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final String ISSUER = "alex-app.fr";

    public record Status(boolean required, boolean enrolled, boolean pendingEnrollment, boolean sessionVerified,
            Instant verifiedAt, Instant verificationValidUntil, Instant stepUpValidUntil, int recoveryCodesRemaining,
            Instant lockedUntil) {
    }

    public record Enrollment(String otpauthUri, String secretBase32, Instant expiresAt) {
    }

    /** A confirmed enrolment: the new session cookie value and the recovery codes (shown once). */
    public record Confirmed(String sessionToken, List<String> recoveryCodes) {
    }

    public record AdminView(boolean enrolled, Instant activatedAt, Instant lastUsedAt, int recoveryCodesRemaining,
            Instant lockedUntil) {
    }

    private final OtpRepository otps;
    private final OtpSecretBox box;
    private final UserRepository users;
    private final SessionRepository sessions;
    private final PasswordService passwords;
    private final Outbox outbox;
    private final AdminEvents events;
    private final AdminMfaProperties config;
    private final AlexProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public OtpService(OtpRepository otps, OtpSecretBox box, UserRepository users, SessionRepository sessions,
            PasswordService passwords, Outbox outbox, AdminEvents events, AdminMfaProperties config,
            AlexProperties properties, Clock clock) {
        this.otps = otps;
        this.box = box;
        this.users = users;
        this.sessions = sessions;
        this.passwords = passwords;
        this.outbox = outbox;
        this.events = events;
        this.config = config;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Status status(AuthUser user) {
        Instant now = clock.instant();
        var otp = otps.find(user.id());
        boolean enrolled = otp.map(o -> o.status() == OtpRepository.Status.ACTIVE).orElse(false);
        boolean pending = otp.map(o -> o.status() == OtpRepository.Status.PENDING || o.pendingSecret() != null)
                .orElse(false);
        Instant verifiedUntil = user.mfaVerifiedAt() == null ? null : user.mfaVerifiedAt().plus(config.maxAge());
        Instant stepUpUntil = user.mfaStepUpAt() == null ? null : user.mfaStepUpAt().plus(config.stepUpTtl());
        boolean verified = verifiedUntil != null && verifiedUntil.isAfter(now);
        Instant locked = otp.map(Otp::lockedUntil).filter(l -> l.isAfter(now)).orElse(null);
        return new Status(config.required() && user.admin(), enrolled, pending, verified, user.mfaVerifiedAt(),
                verifiedUntil, stepUpUntil != null && stepUpUntil.isAfter(now) ? stepUpUntil : null,
                enrolled ? otps.liveRecoveryCodeCount(user.id()) : 0, locked);
    }

    /**
     * Starts an enrolment: the password again, and if a factor is already active, a fresh step-up (replacing the
     * device needs the old one, or a recovery code).
     */
    @Transactional
    public Enrollment enroll(AuthUser user, String password) {
        requireAdmin(user);
        if (!box.configured()) {
            box.seal(new byte[0], user.id()); // throws OTP_NOT_CONFIGURED
        }
        Instant now = clock.instant();
        UserRepository.User account = users.findById(user.id()).orElseThrow(ApiException::unauthenticated);
        if (!passwords.matches(password, account.passwordHash())) {
            throw ApiException.validation("password", "WRONG_PASSWORD", "This is not your password.");
        }
        byte[] secret = new byte[20];
        random.nextBytes(secret);
        byte[] sealed = box.seal(secret, user.id());
        Instant expires = now.plus(config.enrollmentTtl());
        var existing = otps.find(user.id());
        if (existing.isPresent() && existing.get().status() == OtpRepository.Status.ACTIVE) {
            if (!stepUpFresh(user, now)) {
                throw new ApiException(HttpStatus.CONFLICT, "OTP_ALREADY_ENROLLED",
                        "A second factor is already set: confirm with its code (step-up) to replace it.");
            }
            otps.startReplacement(user.id(), sealed, box.keyId(), expires);
        } else {
            otps.startPending(user.id(), sealed, box.keyId(), now);
        }
        return new Enrollment(otpauthUri(account.email(), secret), Base32.encode(secret), expires);
    }

    /** The first code of the new secret: the factor becomes active, the session verified, new recovery codes. */
    @Transactional(noRollbackFor = ApiException.class)
    public Confirmed confirm(AuthUser user, String code) {
        requireAdmin(user);
        Instant now = clock.instant();
        Otp otp = otps.lock(user.id()).orElseThrow(OtpService::enrollmentExpired);
        boolean replacing = otp.status() == OtpRepository.Status.ACTIVE;
        Instant expires = replacing ? otp.pendingExpiresAt() : otp.createdAt().plus(config.enrollmentTtl());
        byte[] sealed = replacing ? otp.pendingSecret() : otp.secret();
        if (sealed == null || expires == null || !expires.isAfter(now)) {
            throw enrollmentExpired();
        }
        refuseIfLocked(otp, now);
        OptionalLong step = Totp.verify(box.open(sealed, user.id()), code, now, 0);
        if (step.isEmpty()) {
            fail(user.id(), otp, now);
        }
        if (replacing) {
            otps.promoteReplacement(user.id(), step.getAsLong(), now);
        } else {
            otps.activate(user.id(), step.getAsLong(), now);
        }
        List<String> codes = newRecoveryCodes(user.id(), now);
        String token = sessions.rotateVerified(user.sessionId(), properties.session().ttl(), now);
        events.record(user.id(), "user:" + user.id(), replacing ? "OTP_REPLACED" : "OTP_ENABLED", Map.of(), now);
        events.emailAdmins(Template.ADMIN_OTP_ENABLED, Map.of("actor", user.email()), now);
        return new Confirmed(token, codes);
    }

    @Transactional
    public void cancelEnrollment(AuthUser user) {
        otps.cancelPending(user.id());
    }

    /** The code (or a recovery code) at login, or again after `max-age`: returns the new session cookie value. */
    @Transactional(noRollbackFor = ApiException.class)
    public String verify(AuthUser user, String code, String recoveryCode) {
        check(user, code, recoveryCode);
        return sessions.rotateVerified(user.sessionId(), properties.session().ttl(), clock.instant());
    }

    /** A fresh code before a sensitive action; valid `step-up-ttl` for the session. */
    @Transactional(noRollbackFor = ApiException.class)
    public Instant stepUp(AuthUser user, String code, String recoveryCode) {
        Instant now = clock.instant();
        if (user.mfaVerifiedAt() == null || !user.mfaVerifiedAt().plus(config.maxAge()).isAfter(now)) {
            throw mfaRequired();
        }
        check(user, code, recoveryCode);
        sessions.markStepUp(user.sessionId(), now);
        return now.plus(config.stepUpTtl());
    }

    @Transactional
    public List<String> regenerateRecoveryCodes(AuthUser user) {
        Instant now = clock.instant();
        if (!otps.active(user.id())) {
            throw new ApiException(HttpStatus.CONFLICT, "OTP_NOT_ENROLLED", "No second factor is set.");
        }
        if (!stepUpFresh(user, now)) {
            throw stepUpRequired();
        }
        events.record(user.id(), "user:" + user.id(), "OTP_RECOVERY_CODES_REGENERATED", Map.of(), now);
        return newRecoveryCodes(user.id(), now);
    }

    @Transactional(readOnly = true)
    public AdminView adminView(UUID userId) {
        Instant now = clock.instant();
        return otps.find(userId).filter(o -> o.status() == OtpRepository.Status.ACTIVE)
                .map(o -> new AdminView(true, o.activatedAt(), o.lastUsedAt(), otps.liveRecoveryCodeCount(userId),
                        o.lockedUntil() != null && o.lockedUntil().isAfter(now) ? o.lockedUntil() : null))
                .orElse(new AdminView(false, null, null, 0, null));
    }

    /** Another administrator's lost device: the factor is removed and every session of that account closed. */
    @Transactional
    public void reset(AuthUser actor, UUID userId, String reason) {
        Instant now = clock.instant();
        UserRepository.User target = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such user."));
        if (actor.id().equals(userId)) {
            throw new ApiException(HttpStatus.CONFLICT, "CANNOT_RESET_SELF",
                    "Another administrator must reset your second factor.");
        }
        otps.delete(userId);
        sessions.deleteAllForUser(userId, null);
        events.record(actor.id(), "user:" + userId, "OTP_RESET", Map.of("reason", reason), now);
        events.emailAdmins(Template.ADMIN_OTP_RESET, Map.of("actor", actor.email(), "target", target.email()), now);
    }

    @Transactional
    public void unlock(AuthUser actor, UUID userId) {
        Instant now = clock.instant();
        otps.unlock(userId);
        events.record(actor.id(), "user:" + userId, "OTP_UNLOCKED", Map.of(), now);
    }

    /** True when the session passed a step-up less than `step-up-ttl` ago. */
    public boolean stepUpFresh(AuthUser user, Instant now) {
        return user.mfaStepUpAt() != null && user.mfaStepUpAt().plus(config.stepUpTtl()).isAfter(now);
    }

    // --- verification core

    private void check(AuthUser user, String code, String recoveryCode) {
        Instant now = clock.instant();
        Otp otp = otps.lock(user.id()).filter(o -> o.status() == OtpRepository.Status.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "MFA_ENROLLMENT_REQUIRED",
                        "Set up your authenticator app first."));
        refuseIfLocked(otp, now);
        if (recoveryCode != null && !recoveryCode.isBlank()) {
            if (!useRecoveryCode(user, recoveryCode, now)) {
                fail(user.id(), otp, now);
            }
            otps.recordSuccess(user.id(), otp.lastUsedStep(), now);
            return;
        }
        OptionalLong step = Totp.verify(box.open(otp.secret(), user.id()), code, now, otp.lastUsedStep());
        if (step.isEmpty()) {
            fail(user.id(), otp, now);
        }
        otps.recordSuccess(user.id(), step.getAsLong(), now);
    }

    private boolean useRecoveryCode(AuthUser user, String raw, Instant now) {
        String normalized = normalizeRecoveryCode(raw);
        for (RecoveryCode candidate : otps.liveRecoveryCodes(user.id())) {
            if (passwords.matches(normalized, candidate.hash())) {
                otps.useRecoveryCode(candidate.id(), now);
                int left = otps.liveRecoveryCodeCount(user.id());
                UserRepository.User account = users.findById(user.id()).orElseThrow();
                outbox.enqueue(user.id(), account.email(), Template.ADMIN_OTP_RECOVERY_USED, account.locale(),
                        Map.of("remaining", Integer.toString(left)), now);
                events.record(user.id(), "user:" + user.id(), "OTP_RECOVERY_CODE_USED",
                        Map.of("remaining", left), now);
                return true;
            }
        }
        return false;
    }

    /** Counts a failure in its window; at `max-failures` the factor is locked. Always throws. */
    private void fail(UUID userId, Otp otp, Instant now) {
        boolean sameWindow = otp.failedWindowStart() != null
                && otp.failedWindowStart().plus(config.failureWindow()).isAfter(now);
        int count = sameWindow ? otp.failedCount() + 1 : 1;
        Instant start = sameWindow ? otp.failedWindowStart() : now;
        if (count >= config.maxFailures()) {
            Instant until = now.plus(config.lockDuration());
            otps.recordFailure(userId, 0, null, until);
            users.findById(userId).ifPresent(u -> outbox.enqueue(userId, u.email(), Template.ADMIN_OTP_FAILURES,
                    u.locale(), Map.of(), now));
            events.record(userId, "user:" + userId, "OTP_LOCKED", Map.of(), now);
            throw locked(Duration.between(now, until));
        }
        otps.recordFailure(userId, count, start, null);
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OTP", "This code is wrong, expired or already used.");
    }

    private static void refuseIfLocked(Otp otp, Instant now) {
        if (otp.lockedUntil() != null && otp.lockedUntil().isAfter(now)) {
            throw locked(Duration.between(now, otp.lockedUntil()));
        }
    }

    private List<String> newRecoveryCodes(UUID userId, Instant now) {
        List<String> codes = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            StringBuilder code = new StringBuilder();
            for (int c = 0; c < 10; c++) {
                code.append(RECOVERY_ALPHABET.charAt(random.nextInt(RECOVERY_ALPHABET.length())));
            }
            codes.add(code.substring(0, 5) + "-" + code.substring(5));
            hashes.add(passwords.hash(code.toString()));
        }
        otps.replaceRecoveryCodes(userId, hashes, now);
        return codes;
    }

    /** What people type: case, spaces and dashes do not matter. (pure, tested) */
    static String normalizeRecoveryCode(String raw) {
        return raw.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
    }

    /** The URI the QR code encodes (Key Uri Format of authenticator apps). (pure, tested) */
    static String otpauthUri(String email, byte[] secret) {
        String label = URLEncoder.encode(ISSUER + ":" + email, StandardCharsets.UTF_8).replace("+", "%20");
        return "otpauth://totp/" + label + "?secret=" + Base32.encode(secret) + "&issuer=" + ISSUER
                + "&algorithm=SHA1&digits=" + Totp.DIGITS + "&period=" + Totp.STEP_SECONDS;
    }

    private static void requireAdmin(AuthUser user) {
        if (!user.admin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only administrators use a second factor.");
        }
    }

    static ApiException mfaRequired() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "MFA_REQUIRED", "Enter the code of your authenticator app.");
    }

    static ApiException stepUpRequired() {
        return new ApiException(HttpStatus.FORBIDDEN, "STEP_UP_REQUIRED",
                "Confirm this action with a code of your authenticator app.");
    }

    private static ApiException enrollmentExpired() {
        return new ApiException(HttpStatus.BAD_REQUEST, "ENROLLMENT_EXPIRED", "Start the setup again.");
    }

    private static ApiException locked(Duration retryAfter) {
        return ApiException.tooManyRequests("OTP_LOCKED", "Too many wrong codes: try again later.", retryAfter);
    }
}
