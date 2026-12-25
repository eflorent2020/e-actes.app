package fr.alex_app.api.maintenance;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.SessionRepository;
import fr.alex_app.api.account.UserRepository;
import fr.alex_app.api.account.UserTokenRepository;
import fr.alex_app.api.mail.OutboxWorker;
import fr.alex_app.api.oauth.AuthorizationCodeRepository;
import fr.alex_app.api.oauth.GrantRepository;
import fr.alex_app.api.oauth.RefreshTokenRepository;

/** Daily cleanup (retention rules at the end of V2__user_accounts.sql): keep personal data no longer than needed. */
@Component
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private final UserRepository users;
    private final UserTokenRepository tokens;
    private final SessionRepository sessions;
    private final OutboxWorker outbox;
    private final AuthorizationCodeRepository codes;
    private final RefreshTokenRepository refreshTokens;
    private final GrantRepository grants;
    private final Clock clock;

    public RetentionJob(UserRepository users, UserTokenRepository tokens, SessionRepository sessions,
            OutboxWorker outbox, AuthorizationCodeRepository codes, RefreshTokenRepository refreshTokens,
            GrantRepository grants, Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.sessions = sessions;
        this.outbox = outbox;
        this.codes = codes;
        this.refreshTokens = refreshTokens;
        this.grants = grants;
        this.clock = clock;
    }

    @Scheduled(cron = "0 17 3 * * *", zone = "Europe/Paris")
    @Transactional
    public void run() {
        Instant now = clock.instant();
        int unverified = users.deleteUnverifiedBefore(now.minus(Duration.ofDays(7)));
        int userTokens = tokens.deleteStale(now.minus(Duration.ofDays(7)));
        int expiredSessions = sessions.deleteExpired(now);
        int mails = outbox.deleteOld(now.minus(Duration.ofDays(30)), now.minus(Duration.ofDays(90)));
        int oauthCodes = codes.deleteStale(now.minus(Duration.ofDays(1)));
        int refresh = refreshTokens.deleteStale(now.minus(Duration.ofDays(1)));
        int oldGrants = grants.deleteOld(now.minus(Duration.ofDays(30)));
        log.info("retention: {} unconfirmed accounts, {} email tokens, {} sessions, {} emails, {} codes, "
                + "{} refresh tokens, {} devices deleted", unverified, userTokens, expiredSessions, mails, oauthCodes,
                refresh, oldGrants);
    }
}
