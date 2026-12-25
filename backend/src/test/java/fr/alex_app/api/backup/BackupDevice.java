package fr.alex_app.api.backup;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import fr.alex_app.api.oauth.AccessTokenIssuer;
import fr.alex_app.api.oauth.GrantRepository;

/** One desktop app of one account: its DPoP key, its grant, its backup key pair (public half only here). */
final class BackupDevice {
    private final AccessTokenIssuer issuer;
    final UUID userId;
    final List<String> roles;
    final ECKey dpop = new ECKeyGenerator(Curve.P_256).generate();
    final UUID grantId;
    final byte[] devicePub = BackupFixtures.randomPublicKey();

    BackupDevice(AccessTokenIssuer issuer, GrantRepository grants, UUID userId, String... roles) throws Exception {
        this.issuer = issuer;
        this.userId = userId;
        this.roles = List.of(roles);
        this.grantId = grants.create(userId, "eactes-desktop", "Poste " + UUID.randomUUID().toString().substring(0, 4),
                dpop.computeThumbprint().toString(), List.of(BackupFixtures.BACKUP), List.of("backup:rw"),
                Instant.now().plusSeconds(86_400), Instant.now());
    }

    String token(String audience) throws Exception {
        return token(audience, "backup:rw");
    }

    String token(String audience, String scope) throws Exception {
        return issuer.issue(userId, roles, audience, scope, grantId, "eactes-desktop", dpop.computeThumbprint().toString());
    }

    MockHttpServletRequestBuilder call(HttpMethod method, String path) throws Exception {
        return signed(method, path, token(BackupFixtures.BACKUP), "http://localhost" + path.replaceAll("\\?.*", ""));
    }

    /** A request to another resource of the API (the account, /desktop/v1). */
    MockHttpServletRequestBuilder call(HttpMethod method, String path, String audience, String scope) throws Exception {
        return signed(method, path, token(audience, scope), "http://localhost" + path.replaceAll("\\?.*", ""));
    }

    MockHttpServletRequestBuilder signed(HttpMethod method, String path, String token, String htu) throws Exception {
        return unversioned(method, path, token, htu).header("X-Eactes-Client", BackupFixtures.CLIENT);
    }

    MockHttpServletRequestBuilder unversioned(HttpMethod method, String path, String token, String htu) throws Exception {
        return request(method, path).header("Authorization", "DPoP " + token).header("DPoP", proof(method.name(), htu, token));
    }

    String proof(String htm, String htu, String token) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().jwtID(UUID.randomUUID().toString()).claim("htm", htm)
                .claim("htu", htu).claim("ath", BackupFixtures.ath(token)).issueTime(new Date()).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt"))
                .jwk(dpop.toPublicJWK()).build(), claims);
        jwt.sign(new ECDSASigner(dpop));
        return jwt.serialize();
    }
}
