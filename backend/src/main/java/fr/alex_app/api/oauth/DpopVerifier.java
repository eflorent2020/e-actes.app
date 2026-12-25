package fr.alex_app.api.oauth;

import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * Checks a DPoP proof (RFC 9449 §4.3) sent to the token endpoint and returns the thumbprint of the key that signed
 * it. Only ES256 with a public P-256 key is accepted (what the desktop app's WebCrypto key is); everything else,
 * including `none` and HMAC algorithms, is refused before any cryptography. Signature checks are Nimbus JOSE's.
 */
@Component
public class DpopVerifier {

    static final Duration MAX_AGE = Duration.ofSeconds(60);
    private static final JOSEObjectType DPOP = new JOSEObjectType("dpop+jwt");

    private final Clock clock;
    private final DpopNonces nonces;
    /** jti -> when it can be forgotten (a proof older than its nonce lifetime is refused anyway). */
    private final Map<String, Instant> seen = new ConcurrentHashMap<>();

    public DpopVerifier(Clock clock, DpopNonces nonces) {
        this.clock = clock;
        this.nonces = nonces;
    }

    /** @return the RFC 7638 SHA-256 thumbprint of the proof's key (base64url) */
    public String verify(String proof, String method, String uri) {
        SignedJWT jwt = parse(proof);
        JWSHeader header = jwt.getHeader();
        if (!DPOP.equals(header.getType()) || !JWSAlgorithm.ES256.equals(header.getAlgorithm())) {
            throw OAuthException.invalidProof("typ must be dpop+jwt and alg ES256");
        }
        ECKey key = publicP256(header.getJWK());
        try {
            if (!jwt.verify(new ECDSAVerifier(key))) {
                throw OAuthException.invalidProof("bad signature");
            }
        } catch (JOSEException e) {
            throw OAuthException.invalidProof("bad signature");
        }
        JWTClaimsSet claims = claims(jwt);
        String jti = claims.getJWTID();
        if (jti == null || jti.isBlank() || jti.length() > 256) {
            throw OAuthException.invalidProof("jti required");
        }
        if (!method.equals(stringClaim(claims, "htm")) || !uri.equals(stringClaim(claims, "htu"))) {
            throw OAuthException.invalidProof("htm/htu do not match this request");
        }
        Instant now = clock.instant();
        Date iat = claims.getIssueTime();
        if (iat == null || Duration.between(iat.toInstant(), now).abs().compareTo(MAX_AGE) > 0) {
            throw OAuthException.invalidProof("iat too far from now");
        }
        if (!nonces.valid(stringClaim(claims, "nonce"))) {
            throw OAuthException.useNonce();
        }
        if (seen.putIfAbsent(jti, now.plus(DpopNonces.LIFETIME).plus(MAX_AGE)) != null) {
            throw OAuthException.invalidProof("proof already used");
        }
        try {
            return key.computeThumbprint().toString();
        } catch (JOSEException e) {
            throw OAuthException.invalidProof("cannot compute the key thumbprint");
        }
    }

    @Scheduled(fixedDelay = 1, timeUnit = java.util.concurrent.TimeUnit.MINUTES)
    void forgetOldProofs() {
        Instant now = clock.instant();
        seen.values().removeIf(until -> until.isBefore(now));
    }

    private static SignedJWT parse(String proof) {
        if (proof == null || proof.length() > 4096) {
            throw OAuthException.invalidProof("one DPoP proof header is required");
        }
        try {
            return SignedJWT.parse(proof);
        } catch (ParseException e) {
            throw OAuthException.invalidProof("unreadable proof");
        }
    }

    private static ECKey publicP256(JWK jwk) {
        if (!(jwk instanceof ECKey ec) || jwk.isPrivate() || !Curve.P_256.equals(ec.getCurve())) {
            throw OAuthException.invalidProof("jwk must be a public P-256 key");
        }
        return ec;
    }

    private static JWTClaimsSet claims(SignedJWT jwt) {
        try {
            return jwt.getJWTClaimsSet();
        } catch (ParseException e) {
            throw OAuthException.invalidProof("unreadable claims");
        }
    }

    private static String stringClaim(JWTClaimsSet claims, String name) {
        try {
            return claims.getStringClaim(name);
        } catch (ParseException e) {
            throw OAuthException.invalidProof(name + " must be a string");
        }
    }
}
