package fr.alex_app.api.oauth;

import java.util.Date;
import java.util.UUID;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import fr.alex_app.api.common.Tokens;

/** What the desktop app holds: its DPoP key pair, a PKCE verifier, and the proofs it signs. */
final class DesktopApp {

    final ECKey key;
    final String verifier = Tokens.newToken() + "-pkce";
    final String state = Tokens.newToken();

    DesktopApp() throws Exception {
        this.key = new ECKeyGenerator(Curve.P_256).generate();
    }

    String jkt() throws Exception {
        return key.computeThumbprint().toString();
    }

    String challenge() {
        return Tokens.s256(verifier);
    }

    String proof(String htu, String nonce) throws Exception {
        return proof(key, "POST", htu, nonce, new Date());
    }

    static String proof(ECKey key, String htm, String htu, String nonce, Date iat) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .jwtID(UUID.randomUUID().toString()).claim("htm", htm).claim("htu", htu).issueTime(iat);
        if (nonce != null) {
            claims.claim("nonce", nonce);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("dpop+jwt")).jwk(key.toPublicJWK()).build(), claims.build());
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }
}
