package fr.alex_app.api.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;

import fr.alex_app.api.common.Tokens;
import fr.alex_app.api.config.EactesProperties;

/**
 * ES256 (P-256) signing keys for access tokens, held in memory only: the private keys never reach the disk, the
 * database, a backup or a log. Timeline of a key (rotation R, default 24 h; access token lifetime T, 5 min):
 *
 *   published as "next"  -> signs ("active")    -> published as "previous" -> gone
 *   signFrom - 1 h          signFrom ... + R       until + T + 1 min skew
 *
 * so a service that caches the JWKS (10 min) already knows a key before the first token it signs, and still knows
 * it until the last token it signed expires. A restart starts over with a fresh key: tokens signed before it fail
 * verification, and the desktop app refreshes (it holds a refresh token, the user sees nothing).
 */
@Component
public class SigningKeys {

    private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);
    static final Duration PUBLISH_AHEAD = Duration.ofHours(1);
    static final Duration SKEW = Duration.ofMinutes(1);
    private static final DateTimeFormatter KID_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm").withZone(ZoneOffset.UTC);

    private record Key(ECKey jwk, Instant signFrom, Instant publishUntil) {
    }

    private final Clock clock;
    private final Duration rotation;
    private final Duration retainAfterUse;
    private Key active;
    private Key next;
    private Key previous;

    public SigningKeys(Clock clock, EactesProperties properties) {
        this.clock = clock;
        this.rotation = properties.oauth().keyRotation();
        this.retainAfterUse = properties.oauth().accessTokenTtl().plus(SKEW);
        if (rotation.compareTo(PUBLISH_AHEAD.multipliedBy(2)) < 0) {
            throw new IllegalStateException("eactes.oauth.key-rotation must be at least 2 h");
        }
        this.active = generate(clock.instant());
    }

    /** The key that signs now. */
    public synchronized ECKey signingKey() {
        return active.jwk();
    }

    /** Public halves of every published key: active, next (if announced), previous (if still needed). */
    public synchronized JWKSet publicJwks() {
        List<com.nimbusds.jose.jwk.JWK> keys = new ArrayList<>();
        keys.add(active.jwk().toPublicJWK());
        if (next != null) {
            keys.add(next.jwk().toPublicJWK());
        }
        if (previous != null) {
            keys.add(previous.jwk().toPublicJWK());
        }
        return new JWKSet(keys);
    }

    @Scheduled(fixedDelay = 1, timeUnit = java.util.concurrent.TimeUnit.MINUTES)
    public synchronized void rotate() {
        Instant now = clock.instant();
        Instant nextSignFrom = active.signFrom().plus(rotation);
        if (next == null && !now.isBefore(nextSignFrom.minus(PUBLISH_AHEAD))) {
            next = generate(nextSignFrom);
            log.info("oauth: next signing key {} published, signs from {}", next.jwk().getKeyID(), nextSignFrom);
        }
        if (next != null && !now.isBefore(next.signFrom())) {
            previous = new Key(active.jwk(), active.signFrom(), now.plus(retainAfterUse));
            active = next;
            next = null;
            log.info("oauth: signing key {} active", active.jwk().getKeyID());
        }
        if (previous != null && !now.isBefore(previous.publishUntil())) {
            log.info("oauth: signing key {} withdrawn", previous.jwk().getKeyID());
            previous = null;
        }
    }

    private static Key generate(Instant signFrom) {
        try {
            byte[] suffix = new byte[6];
            new java.security.SecureRandom().nextBytes(suffix);
            String kid = KID_TIME.format(signFrom) + "-" + Tokens.base64Url(suffix);
            ECKey jwk = new ECKeyGenerator(Curve.P_256)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.ES256)
                    .keyID(kid)
                    .generate();
            return new Key(jwk, signFrom, null);
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot generate a P-256 key", e);
        }
    }
}
