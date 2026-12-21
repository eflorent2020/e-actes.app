package app.eactes.api.oauth;

import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import app.eactes.api.config.EactesProperties;

/** Access tokens: RFC 9068 JWT (`typ: at+jwt`), ES256, one audience, DPoP-bound (`cnf.jkt`, RFC 9449 §6). */
@Component
public class AccessTokenIssuer {

    private final SigningKeys keys;
    private final EactesProperties.OAuth config;
    private final Clock clock;

    public AccessTokenIssuer(SigningKeys keys, EactesProperties properties, Clock clock) {
        this.keys = keys;
        this.config = properties.oauth();
        this.clock = clock;
    }

    public String issue(UUID userId, List<String> roles, String audience, String scope, UUID grantId, String jkt) {
        Instant now = clock.instant();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(config.issuer())
                .subject(userId.toString())
                .audience(audience)
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now))
                .expirationTime(Date.from(now.plus(config.accessTokenTtl())))
                .jwtID(UUID.randomUUID().toString())
                .claim("client_id", config.clientId())
                .claim("scope", scope)
                .claim("roles", roles)
                .claim("sid", grantId.toString())
                .claim("cnf", Map.of("jkt", jkt))
                .build();
        ECKey key = keys.signingKey();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("at+jwt"))
                .keyID(key.getKeyID())
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        try {
            jwt.sign(new ECDSASigner(key));
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot sign an access token", e);
        }
        return jwt.serialize();
    }
}
