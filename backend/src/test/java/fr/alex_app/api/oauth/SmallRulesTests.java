package fr.alex_app.api.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.MutableClock;
import fr.alex_app.api.common.Tokens;

/** Rules small in complexity but built on a regular expression or on bytes (AGENT.md: tested). */
class SmallRulesTests {

    @Test
    void aRevokedDeviceIsToldACoarseReason() {
        assertThat(OAuthService.revocationReason("PASSWORD_CHANGED")).isEqualTo(OAuthException.Reason.PASSWORD_CHANGED);
        assertThat(OAuthService.revocationReason("SIGN_OUT")).isEqualTo(OAuthException.Reason.SIGNED_OUT);
        assertThat(OAuthService.revocationReason("KEY_MISMATCH")).isEqualTo(OAuthException.Reason.SECURITY);
        assertThat(OAuthService.revocationReason("USER")).isEqualTo(OAuthException.Reason.REVOKED);
        assertThat(OAuthService.revocationReason(null)).isEqualTo(OAuthException.Reason.REVOKED);
        assertThat(OAuthException.Reason.PASSWORD_CHANGED.code()).isEqualTo("password_changed");
    }

    @Test
    void tokensHaveOneExactShape() {
        String token = Tokens.newToken();
        assertThat(token).hasSize(43);
        assertThat(Tokens.wellFormed(token)).isTrue();
        assertThat(Tokens.wellFormed(token + "A")).isFalse();
        assertThat(Tokens.wellFormed(token.substring(1) + "=")).isFalse();
        assertThat(Tokens.wellFormed(token.substring(1) + "+")).isFalse();
        assertThat(Tokens.wellFormed(token + "\n")).isFalse();
        assertThat(Tokens.wellFormed(null)).isFalse();
        // RFC 7636 appendix B
        assertThat(Tokens.s256("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
                .isEqualTo("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
    }

    @Test
    void deviceNamesAreCleaned() {
        assertThat(OAuthService.cleanDeviceName("  MacBook\u0000 du\n cabinet ", "fallback")).isEqualTo("MacBook du cabinet");
        assertThat(OAuthService.cleanDeviceName("\u0007\u0008", "fallback")).isEqualTo("fallback");
        assertThat(OAuthService.cleanDeviceName(null, "fallback")).isEqualTo("fallback");
        assertThat(OAuthService.cleanDeviceName("x".repeat(100), "fallback")).hasSize(64);
    }

    @Test
    void noncesCannotBeForgedOrReused() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-21T10:00:00Z"));
        DpopNonces nonces = new DpopNonces(clock);
        String nonce = nonces.issue();
        assertThat(nonces.valid(nonce)).isTrue();
        // another server instance (another key) does not accept it
        assertThat(new DpopNonces(clock).valid(nonce)).isFalse();
        // a timestamp moved forward without the key: the MAC no longer matches
        byte[] raw = Base64.getUrlDecoder().decode(nonce);
        ByteBuffer.wrap(raw).putLong(0, clock.instant().getEpochSecond() + 3600);
        assertThat(nonces.valid(Base64.getUrlEncoder().withoutPadding().encodeToString(raw))).isFalse();
        assertThat(nonces.valid("not base64 !")).isFalse();
        assertThat(nonces.valid("")).isFalse();
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));
        assertThat(nonces.valid(nonce)).isFalse();
    }
}
