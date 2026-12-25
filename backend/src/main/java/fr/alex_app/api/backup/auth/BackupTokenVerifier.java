package fr.alex_app.api.backup.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import fr.alex_app.api.backup.BackupProperties;
import fr.alex_app.api.config.EactesProperties;
import fr.alex_app.api.oauth.SigningKeys;

/**
 * The API as resource server of its own backup service (DESIGN.md §2, same checks as ocr and mcp): an access token
 * presented as {@code Authorization: DPoP <jwt>} (never Bearer), JOSE header checked before any key (ES256, at+jwt,
 * kid), signature by one of the API's own published keys (no JWKS round trip), issuer, audience = the backup
 * resource, validity window, client {@code eactes-desktop}, then the request's DPoP proof (htm, htu, iat, ath, jti
 * replay, key = cnf.jkt), scope and roles. Whether the device (grant) is still live is checked by the filter, in the
 * database, so a revocation applies to the very next request.
 */
@Component
public class BackupTokenVerifier {

    static final String CLIENT = "eactes-desktop";
    static final String SCOPE = "backup:rw";
    private static final JOSEObjectType ACCESS_TOKEN = new JOSEObjectType("at+jwt");
    private static final JOSEObjectType DPOP = new JOSEObjectType("dpop+jwt");
    private static final Duration SKEW = Duration.ofSeconds(60);
    private static final Duration PROOF_AGE = Duration.ofSeconds(60);
    private static final Duration REPLAY = Duration.ofMinutes(5);
    private static final int MAX_LENGTH = 8192;
    private static final int MAX_SEEN = 50_000;

    /** The verified identity carried by the token. */
    public record Verified(UUID userId, UUID grantId) {
    }

    private final SigningKeys keys;
    private final String issuer;
    private final String resource;
    private final String scope;
    private final List<String> roles;
    private final Clock clock;
    private final Map<String, Instant> seen = new ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    public BackupTokenVerifier(SigningKeys keys, EactesProperties properties, BackupProperties backup, Clock clock) {
        this(keys, properties, backup.resource(), SCOPE, clock);
    }

    /**
     * A verifier for another resource of the desktop app served by this API (the account, DESIGN.md §4): same checks,
     * that resource's audience, scope and roles.
     */
    public BackupTokenVerifier(SigningKeys keys, EactesProperties properties, String resource, String scope, Clock clock) {
        this.keys = keys;
        this.issuer = properties.oauth().issuer();
        this.resource = resource;
        this.scope = scope;
        EactesProperties.OAuth.Resource configured = properties.oauth().resource(resource);
        this.roles = configured == null ? List.of() : configured.roles();
        this.clock = clock;
    }

    /** The scope this verifier requires (in the WWW-Authenticate challenge of a 403). */
    String scope() {
        return scope;
    }

    /** @param urls the URLs this request may be named by (htu): as received, and as published behind the proxy */
    public Verified verify(String authorization, List<String> proofHeaders, String method, java.util.Collection<String> urls) {
        String token = dpopToken(authorization);
        SignedJWT jwt = parse(token, "access token");
        checkHeader(jwt);
        checkSignature(jwt, keys.publicJwks().getKeyByKeyId(jwt.getHeader().getKeyID()));
        JWTClaimsSet claims = claims(jwt);
        checkClaims(claims);
        checkProof(proofHeaders, method, urls, sha256(token), boundKey(claims));
        checkScopeAndRoles(claims);
        return new Verified(UUID.fromString(text(claims, "sub")), UUID.fromString(text(claims, "sid")));
    }

    private static String dpopToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "DPoP ", 0, 5)) {
            throw BackupAccessDenied.invalidToken("Authorization: DPoP <token> required");
        }
        String token = authorization.substring(5).trim();
        if (token.isEmpty() || token.length() > MAX_LENGTH) {
            throw BackupAccessDenied.invalidToken("token missing or too long");
        }
        return token;
    }

    private static void checkHeader(SignedJWT jwt) {
        String kid = jwt.getHeader().getKeyID();
        if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm()) || !ACCESS_TOKEN.equals(jwt.getHeader().getType())
                || kid == null || kid.isBlank() || kid.length() > 256) {
            throw BackupAccessDenied.invalidToken("alg ES256, typ at+jwt and a kid required");
        }
    }

    private static void checkSignature(SignedJWT jwt, JWK key) {
        if (!(key instanceof ECKey ec)) {
            throw BackupAccessDenied.invalidToken("unknown signing key");
        }
        try {
            if (!jwt.verify(new ECDSAVerifier(ec))) {
                throw BackupAccessDenied.invalidToken("bad signature");
            }
        } catch (JOSEException e) {
            throw BackupAccessDenied.invalidToken("bad signature");
        }
    }

    private void checkClaims(JWTClaimsSet claims) {
        Instant now = clock.instant();
        Date exp = claims.getExpirationTime();
        Date nbf = claims.getNotBeforeTime();
        boolean ok = issuer.equals(text(claims, "iss"))
                && claims.getAudience().contains(resource)
                && exp != null && now.isBefore(exp.toInstant().plus(SKEW))
                && (nbf == null || !now.isBefore(nbf.toInstant().minus(SKEW)))
                && CLIENT.equals(text(claims, "client_id"))
                && uuid(text(claims, "sub")) && uuid(text(claims, "sid"));
        if (!ok) {
            throw BackupAccessDenied.invalidToken("iss, aud, exp, nbf, client_id, sub or sid not acceptable");
        }
    }

    private static String boundKey(JWTClaimsSet claims) {
        if (!(claims.getClaim("cnf") instanceof Map<?, ?> cnf) || !(cnf.get("jkt") instanceof String jkt) || jkt.isBlank()) {
            throw BackupAccessDenied.invalidToken("token not bound to a key (cnf.jkt)");
        }
        return jkt;
    }

    private void checkProof(List<String> headers, String method, java.util.Collection<String> urls, String ath, String jkt) {
        if (headers == null || headers.size() != 1) {
            throw BackupAccessDenied.invalidToken("exactly one DPoP header required");
        }
        SignedJWT proof = parse(headers.get(0), "proof");
        if (!DPOP.equals(proof.getHeader().getType()) || !JWSAlgorithm.ES256.equals(proof.getHeader().getAlgorithm())) {
            throw BackupAccessDenied.invalidToken("proof: typ dpop+jwt and alg ES256 required");
        }
        ECKey key = publicP256(proof.getHeader().getJWK());
        checkSignature(proof, key);
        JWTClaimsSet c = claims(proof);
        Instant now = clock.instant();
        Date iat = c.getIssueTime();
        String jti = c.getJWTID();
        boolean ok = method.equals(text(c, "htm")) && urls.contains(text(c, "htu")) && ath.equals(text(c, "ath"))
                && iat != null && Duration.between(iat.toInstant(), now).abs().compareTo(PROOF_AGE) <= 0
                && jti != null && !jti.isBlank() && jti.length() <= 256
                && jkt.equals(thumbprint(key));
        if (!ok) {
            throw BackupAccessDenied.invalidToken("proof: htm, htu, ath, iat, jti or key do not match");
        }
        if (seen.size() >= MAX_SEEN || seen.putIfAbsent(jti, now.plus(REPLAY)) != null) {
            throw BackupAccessDenied.invalidToken("proof already used");
        }
    }

    private void checkScopeAndRoles(JWTClaimsSet claims) {
        String scope = claims.getClaim("scope") instanceof String s ? s : "";
        List<String> granted;
        try {
            granted = claims.getStringListClaim("roles");
        } catch (ParseException e) {
            granted = null;
        }
        if (!List.of(scope.split(" ")).contains(this.scope) || granted == null || granted.stream().noneMatch(roles::contains)) {
            throw BackupAccessDenied.insufficientScope("scope " + this.scope + " or an allowed role missing");
        }
    }

    @Scheduled(fixedDelay = 1, timeUnit = java.util.concurrent.TimeUnit.MINUTES)
    void forgetOldProofs() {
        Instant now = clock.instant();
        seen.values().removeIf(until -> until.isBefore(now));
    }

    private static SignedJWT parse(String value, String what) {
        if (value == null || value.isBlank() || value.length() > MAX_LENGTH) {
            throw BackupAccessDenied.invalidToken(what + " missing or too long");
        }
        try {
            return SignedJWT.parse(value);
        } catch (ParseException e) {
            throw BackupAccessDenied.invalidToken(what + " unreadable");
        }
    }

    private static JWTClaimsSet claims(SignedJWT jwt) {
        try {
            return jwt.getJWTClaimsSet();
        } catch (ParseException e) {
            throw BackupAccessDenied.invalidToken("claims unreadable");
        }
    }

    private static ECKey publicP256(JWK jwk) {
        if (!(jwk instanceof ECKey ec) || jwk.isPrivate() || !Curve.P_256.equals(ec.getCurve())) {
            throw BackupAccessDenied.invalidToken("proof: jwk must be a public P-256 key");
        }
        return ec;
    }

    private static String thumbprint(ECKey key) {
        try {
            return key.computeThumbprint().toString();
        } catch (JOSEException e) {
            throw BackupAccessDenied.invalidToken("proof: no thumbprint");
        }
    }

    private static String text(JWTClaimsSet claims, String name) {
        return claims.getClaim(name) instanceof String v && !v.isBlank() ? v : null;
    }

    private static boolean uuid(String value) {
        try {
            return value != null && UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static String sha256(String value) {
        try {
            return Base64URL.encode(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII))).toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
