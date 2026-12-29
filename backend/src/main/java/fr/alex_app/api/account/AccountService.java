package fr.alex_app.api.account;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import fr.alex_app.api.backup.BackupPurge;
import fr.alex_app.api.account.AccountDtos.Account;
import fr.alex_app.api.account.AccountDtos.Billing;
import fr.alex_app.api.account.AccountDtos.BillingRequest;
import fr.alex_app.api.account.UserRepository.User;
import fr.alex_app.api.account.UserTokenRepository.Purpose;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.RateLimiter;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;
import fr.alex_app.api.oauth.GrantRepository;

/**
 * The account lifecycle. Rules that hold everywhere:
 * - no answer reveals whether an address has an account (same 202, same timing: the password is always hashed or
 *   verified, even for unknown addresses);
 * - emailed links are single use and expire; consuming one happens in the same transaction as its effect;
 * - every password change revokes the other sessions and every desktop app.
 */
@Service
public class AccountService {

    static final Duration VERIFY_TTL = Duration.ofHours(48);
    static final Duration RESET_TTL = Duration.ofHours(1);
    static final Duration DELETE_TTL = Duration.ofMinutes(30);
    static final int MAX_LOGIN_FAILURES = 5;
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    /** What a login or an email confirmation hands back to the controller, which sets the cookie. */
    public record LoggedIn(Account account, String sessionToken) {
    }

    private final UserRepository users;
    private final UserTokenRepository tokens;
    private final SessionRepository sessions;
    private final GrantRepository grants;
    private final PasswordService passwords;
    private final Outbox outbox;
    private final RateLimiter limiter;
    private final BillingRepository billing;
    private final AlexProperties properties;
    private final BackupPurge backupPurge;
    private final fr.alex_app.api.security.otp.OtpRepository otps;
    private final Clock clock;

    /** The billing profile changed: copied to the payment provider (billing's CustomerSync). */
    public record BillingProfileSaved(UUID userId) {
    }

    /**
     * An account is about to be deleted, inside the deleting transaction: billing ends its subscriptions at the
     * provider and keeps its accounting rows, anonymised (CONCEPTION-facturation.md §F12).
     */
    public record AccountDeleting(UUID userId) {
    }

    private final org.springframework.context.ApplicationEventPublisher publisher;

    public AccountService(UserRepository users, UserTokenRepository tokens, SessionRepository sessions,
            GrantRepository grants, PasswordService passwords, Outbox outbox, RateLimiter limiter,
            BillingRepository billing, BackupPurge backupPurge, fr.alex_app.api.security.otp.OtpRepository otps,
            AlexProperties properties, Clock clock, org.springframework.context.ApplicationEventPublisher publisher) {
        this.publisher = publisher;
        this.users = users;
        this.tokens = tokens;
        this.sessions = sessions;
        this.grants = grants;
        this.passwords = passwords;
        this.outbox = outbox;
        this.limiter = limiter;
        this.billing = billing;
        this.backupPurge = backupPurge;
        this.otps = otps;
        this.properties = properties;
        this.clock = clock;
    }

    public static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public void register(String rawEmail, String password, String locale, String ip) {
        String email = normalizeEmail(rawEmail);
        limitEmailSending(ip, email);
        passwords.checkPolicy("password", password, email);
        String lang = locale == null ? "fr" : locale;
        Instant now = clock.instant();
        String hash = passwords.hash(password); // always, so an existing address answers as slowly as a new one
        UUID id = users.insert(email, hash, lang, now);
        if (id != null) {
            sendVerification(id, email, lang, now);
            return;
        }
        User existing = users.findByEmail(email).orElseThrow();
        if (existing.verified()) {
            outbox.enqueue(existing.id(), email, Template.ALREADY_REGISTERED, existing.locale(),
                    Map.of("link", link("/compte/mot-de-passe-oublie", null)), now);
        } else {
            sendVerification(existing.id(), email, existing.locale(), now);
        }
    }

    @Transactional
    public LoggedIn verifyEmail(String token, String userAgent) {
        Instant now = clock.instant();
        UUID userId = tokens.consume(token, Purpose.VERIFY_EMAIL, now).orElseThrow(ApiException::invalidToken);
        users.markVerified(userId, now);
        users.recordLoginSuccess(userId, now);
        User user = users.findById(userId).orElseThrow(ApiException::invalidToken);
        return new LoggedIn(profile(user), sessions.create(userId, userAgent, properties.session().ttl(), now));
    }

    @Transactional
    public void resendVerification(String rawEmail, String ip) {
        String email = normalizeEmail(rawEmail);
        limitEmailSending(ip, email);
        users.findByEmail(email).filter(u -> !u.verified())
                .ifPresent(u -> sendVerification(u.id(), email, u.locale(), clock.instant()));
    }

    /**
     * Wrong password, unknown address and locked account all answer 401 INVALID_CREDENTIALS after the same work.
     * Only the right password on an unconfirmed account answers 403 EMAIL_NOT_VERIFIED.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public LoggedIn login(String rawEmail, String password, String ip, String userAgent) {
        String email = normalizeEmail(rawEmail);
        limiter.check("login:ip:" + ip, 30, Duration.ofMinutes(10));
        limiter.check("login:email:" + email, 10, Duration.ofMinutes(10));
        Instant now = clock.instant();
        Optional<User> found = users.findByEmail(email).flatMap(u -> users.lockById(u.id()));
        if (found.isEmpty() || found.get().lockedAt(now)) {
            passwords.matchDummy(password);
            throw invalidCredentials();
        }
        User user = found.get();
        if (!passwords.matches(password, user.passwordHash())) {
            users.recordLoginFailure(user.id(), MAX_LOGIN_FAILURES, now.plus(LOCK_DURATION), now);
            throw invalidCredentials();
        }
        if (!user.verified()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED",
                    "Confirm your email address first: we can send the link again.");
        }
        if (passwords.needsRehash(user.passwordHash())) {
            users.rehashPassword(user.id(), passwords.hash(password));
        }
        users.recordLoginSuccess(user.id(), now);
        Account account = profile(user);
        boolean mfa = user.roles().contains("ADMIN") && otps.active(user.id());
        account = new Account(account.id(), account.email(), account.roles(), account.locale(),
                account.emailVerified(), account.createdAt(), account.passwordChangedAt(), account.billing(), mfa);
        return new LoggedIn(account, sessions.create(user.id(), userAgent, properties.session().ttl(), now));
    }

    @Transactional
    public void logout(long sessionId) {
        sessions.delete(sessionId);
    }

    @Transactional
    public void forgotPassword(String rawEmail, String ip) {
        String email = normalizeEmail(rawEmail);
        limitEmailSending(ip, email);
        Instant now = clock.instant();
        users.findByEmail(email).ifPresent(u -> {
            String token = tokens.issue(u.id(), Purpose.RESET_PASSWORD, RESET_TTL, now);
            outbox.enqueue(u.id(), email, Template.RESET_PASSWORD, u.locale(),
                    Map.of("link", link("/compte/nouveau-mot-de-passe", token)), now);
        });
    }

    /** Also confirms an unconfirmed address: whoever holds the link reads the mailbox. */
    @Transactional
    public void resetPassword(String token, String newPassword) {
        Instant now = clock.instant();
        UUID userId = tokens.consume(token, Purpose.RESET_PASSWORD, now).orElseThrow(ApiException::invalidToken);
        User user = users.lockById(userId).orElseThrow(ApiException::invalidToken);
        passwords.checkPolicy("newPassword", newPassword, user.email()); // throws -> rollback -> link still valid
        users.updatePassword(userId, passwords.hash(newPassword), now);
        users.markVerified(userId, now);
        afterPasswordChange(user, null, now);
    }

    @Transactional(readOnly = true)
    public Account account(UUID userId) {
        return users.findById(userId).map(this::profile).orElseThrow(ApiException::unauthenticated);
    }

    /**
     * The billing profile, whole: the site always posts every field, so an optional field left empty clears it.
     * Everything is checked before anything is written (BillingRules), an invoice is printed from these values.
     */
    @Transactional
    public Billing saveBilling(UUID userId, BillingRequest body) {
        String company = BillingRules.company(body.company());
        PostalAddress address = BillingRules.address(body.address());
        String siren = BillingRules.siren(body.siren());
        String siret = BillingRules.siret(body.siret(), siren);
        String vatNumber = BillingRules.vatNumber(body.vatNumber());
        users.findById(userId).orElseThrow(ApiException::unauthenticated);
        Instant now = clock.instant();
        Billing saved = billing.save(userId, new Billing(company, address, siren, siret, vatNumber, null), now);
        publisher.publishEvent(new BillingProfileSaved(userId));
        return saved;
    }

    @Transactional
    public void changePassword(UUID userId, long sessionId, String current, String newPassword) {
        limiter.check("password:user:" + userId, 10, Duration.ofMinutes(10));
        User user = users.lockById(userId).orElseThrow(ApiException::unauthenticated);
        if (!passwords.matches(current, user.passwordHash())) {
            throw wrongPassword();
        }
        passwords.checkPolicy("newPassword", newPassword, user.email());
        Instant now = clock.instant();
        users.updatePassword(userId, passwords.hash(newPassword), now);
        afterPasswordChange(user, sessionId, now);
    }

    @Transactional
    public void requestDeletion(UUID userId, String password) {
        limiter.check("deletion:user:" + userId, 3, Duration.ofHours(1));
        User user = users.findById(userId).orElseThrow(ApiException::unauthenticated);
        if (!passwords.matches(password, user.passwordHash())) {
            throw wrongPassword();
        }
        Instant now = clock.instant();
        String token = tokens.issue(userId, Purpose.DELETE_ACCOUNT, DELETE_TTL, now);
        outbox.enqueue(userId, user.email(), Template.CONFIRM_DELETION, user.locale(),
                Map.of("link", link("/compte/supprimer", token)), now);
    }

    /**
     * Deletes for good; sessions, tokens, desktop apps and the backup's rows go with the row (ON DELETE CASCADE),
     * and the backup's S3 prefix is queued for immediate erasure.
     */
    @Transactional
    public void confirmDeletion(String token) {
        Instant now = clock.instant();
        UUID userId = tokens.consume(token, Purpose.DELETE_ACCOUNT, now).orElseThrow(ApiException::invalidToken);
        User user = users.lockById(userId).orElseThrow(ApiException::invalidToken);
        outbox.enqueue(userId, user.email(), Template.ACCOUNT_DELETED, user.locale(), Map.of(), now);
        publisher.publishEvent(new AccountDeleting(userId));
        backupPurge.beforeAccountDeletion(userId);
        users.delete(userId);
    }

    private void afterPasswordChange(User user, Long keepSessionId, Instant now) {
        sessions.deleteAllForUser(user.id(), keepSessionId);
        grants.revokeAllForUser(user.id(), "PASSWORD_CHANGED", now);
        outbox.enqueue(user.id(), user.email(), Template.PASSWORD_CHANGED, user.locale(),
                Map.of("link", link("/compte/mot-de-passe-oublie", null)), now);
    }

    /** A user as the site shows them: their account and their billing profile, if any. */
    private Account profile(User user) {
        return Account.of(user, billing.find(user.id()).orElse(null));
    }

    private void sendVerification(UUID userId, String email, String locale, Instant now) {
        String token = tokens.issue(userId, Purpose.VERIFY_EMAIL, VERIFY_TTL, now);
        outbox.enqueue(userId, email, Template.VERIFY_EMAIL, locale, Map.of("link", link("/compte/confirmer", token)),
                now);
    }

    /** Endpoints that send an email: per IP, and per address so nobody can flood someone's mailbox. */
    private void limitEmailSending(String ip, String email) {
        limiter.check("mail:ip:" + ip, 10, Duration.ofHours(1));
        limiter.check("mail:email:" + email, 3, Duration.ofHours(1));
    }

    private String link(String path, String token) {
        URI base = properties.publicUrl();
        UriComponentsBuilder builder = UriComponentsBuilder.fromUri(base).path(path);
        if (token != null) {
            builder.queryParam("token", token);
        }
        return builder.build().toUriString();
    }

    private static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Wrong email or password.");
    }

    private static ApiException wrongPassword() {
        return new ApiException(HttpStatus.FORBIDDEN, "WRONG_PASSWORD", "The password is wrong.");
    }
}
