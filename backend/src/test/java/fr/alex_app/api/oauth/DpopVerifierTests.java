package fr.alex_app.api.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;

import fr.alex_app.api.MutableClock;

class DpopVerifierTests {

    static final String HTU = "https://api.test/oauth/token";

    final MutableClock clock = new MutableClock(Instant.now());
    final DpopNonces nonces = new DpopNonces(clock);
    final DpopVerifier verifier = new DpopVerifier(clock, nonces);

    @Test
    void aValidProofGivesTheKeyThumbprintOnce() throws Exception {
        ECKey key = new ECKeyGenerator(Curve.P_256).generate();
        String proof = DesktopApp.proof(key, "POST", HTU, nonces.issue(), Date.from(clock.instant()));
        assertThat(verifier.verify(proof, "POST", HTU)).isEqualTo(key.computeThumbprint().toString());
        assertError(() -> verifier.verify(proof, "POST", HTU), "invalid_dpop_proof"); // replay
    }

    @Test
    void theRequestMustMatchAndBeFresh() throws Exception {
        ECKey key = new ECKeyGenerator(Curve.P_256).generate();
        Date now = Date.from(clock.instant());
        assertError(() -> verifier.verify(DesktopApp.proof(key, "GET", HTU, nonces.issue(), now), "POST", HTU),
                "invalid_dpop_proof");
        assertError(() -> verifier.verify(DesktopApp.proof(key, "POST", HTU + "?x=1", nonces.issue(), now), "POST",
                HTU), "invalid_dpop_proof");
        Date old = Date.from(clock.instant().minusSeconds(61));
        assertError(() -> verifier.verify(DesktopApp.proof(key, "POST", HTU, nonces.issue(), old), "POST", HTU),
                "invalid_dpop_proof");
        assertError(() -> verifier.verify(DesktopApp.proof(key, "POST", HTU, null, now), "POST", HTU),
                "use_dpop_nonce");
        String nonce = nonces.issue();
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));
        assertError(() -> verifier.verify(DesktopApp.proof(key, "POST", HTU, nonce, Date.from(clock.instant())),
                "POST", HTU), "use_dpop_nonce");
    }

    @Test
    void onlyEs256WithAPublicP256KeyIsAccepted() throws Exception {
        ECKey key = new ECKeyGenerator(Curve.P_256).generate();
        JWTClaimsSet claims = claims();
        // the private key in the header (Nimbus refuses to build it, so the proof is assembled by hand)
        String header = Base64URL.encode(JSONObjectUtils.toJSONString(Map.of("typ", "dpop+jwt", "alg", "ES256",
                "jwk", key.toJSONObject()))).toString();
        String input = header + "." + Base64URL.encode(claims.toString());
        String withPrivate = input + "." + new ECDSASigner(key).sign(new JWSHeader(JWSAlgorithm.ES256),
                input.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(key.toJSONObject()).containsKey("d");
        assertError(() -> verifier.verify(withPrivate, "POST", HTU), "invalid_dpop_proof");
        // HMAC, and no signature at all
        SignedJWT hmac = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256)
                .type(new JOSEObjectType("dpop+jwt")).build(), claims);
        hmac.sign(new MACSigner(new byte[32]));
        assertError(() -> verifier.verify(hmac.serialize(), "POST", HTU), "invalid_dpop_proof");
        assertError(() -> verifier.verify(new PlainJWT(claims).serialize(), "POST", HTU), "invalid_dpop_proof");
        // wrong typ, another curve, a signature by another key
        SignedJWT wrongTyp = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(JOSEObjectType.JWT).jwk(key.toPublicJWK()).build(), claims);
        wrongTyp.sign(new ECDSASigner(key));
        assertError(() -> verifier.verify(wrongTyp.serialize(), "POST", HTU), "invalid_dpop_proof");
        ECKey p384 = new ECKeyGenerator(Curve.P_384).generate();
        SignedJWT otherCurve = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("dpop+jwt")).jwk(p384.toPublicJWK()).build(), claims);
        assertError(() -> verifier.verify(sign(otherCurve, key), "POST", HTU), "invalid_dpop_proof");
        ECKey other = new ECKeyGenerator(Curve.P_256).generate();
        SignedJWT forged = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("dpop+jwt")).jwk(key.toPublicJWK()).build(), claims);
        assertError(() -> verifier.verify(sign(forged, other), "POST", HTU), "invalid_dpop_proof");
        assertError(() -> verifier.verify("not.a.jwt", "POST", HTU), "invalid_dpop_proof");
        assertError(() -> verifier.verify(null, "POST", HTU), "invalid_dpop_proof");
    }

    private JWTClaimsSet claims() {
        return new JWTClaimsSet.Builder().jwtID(UUID.randomUUID().toString()).claim("htm", "POST").claim("htu", HTU)
                .issueTime(Date.from(clock.instant())).claim("nonce", nonces.issue()).build();
    }

    private static String sign(SignedJWT jwt, ECKey key) throws Exception {
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String error) {
        assertThatThrownBy(call).isInstanceOfSatisfying(OAuthException.class, e -> assertThat(e.error()).isEqualTo(error));
    }
}
