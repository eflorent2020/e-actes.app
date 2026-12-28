package fr.alex_app.api.security.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class TotpTests {

    /** RFC 6238 appendix B, SHA-1 seed. */
    private static final byte[] SEED = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @Test
    void rfc6238Vectors() {
        assertThat(Totp.code(SEED, Totp.step(Instant.ofEpochSecond(59)), 8)).isEqualTo("94287082");
        assertThat(Totp.code(SEED, Totp.step(Instant.ofEpochSecond(1111111109)), 8)).isEqualTo("07081804");
        assertThat(Totp.code(SEED, Totp.step(Instant.ofEpochSecond(1111111111)), 8)).isEqualTo("14050471");
        assertThat(Totp.code(SEED, Totp.step(Instant.ofEpochSecond(1234567890)), 8)).isEqualTo("89005924");
        assertThat(Totp.code(SEED, Totp.step(Instant.ofEpochSecond(2000000000)), 8)).isEqualTo("69279037");
        assertThat(Totp.code(SEED, Totp.step(Instant.ofEpochSecond(20000000000L)), 8)).isEqualTo("65353130");
        // six digits are the last six of the same value
        assertThat(Totp.code(SEED, Instant.ofEpochSecond(1111111109))).isEqualTo("081804");
    }

    @Test
    void verificationAcceptsOneStepOfDriftAndNoReplay() {
        Instant now = Instant.ofEpochSecond(1_700_000_000);
        long step = Totp.step(now);
        String previous = Totp.code(SEED, step - 1, 6);
        String next = Totp.code(SEED, step + 1, 6);
        String tooOld = Totp.code(SEED, step - 2, 6);
        assertThat(Totp.verify(SEED, Totp.code(SEED, now), now, 0)).hasValue(step);
        assertThat(Totp.verify(SEED, previous, now, 0)).hasValue(step - 1);
        assertThat(Totp.verify(SEED, next, now, 0)).hasValue(step + 1);
        assertThat(Totp.verify(SEED, tooOld, now, 0)).isEmpty();
        // a step already used, or older than the last one used, is refused
        assertThat(Totp.verify(SEED, Totp.code(SEED, now), now, step)).isEmpty();
        assertThat(Totp.verify(SEED, previous, now, step)).isEmpty();
        assertThat(Totp.verify(SEED, "12345", now, 0)).isEmpty();
        assertThat(Totp.verify(SEED, "abcdef", now, 0)).isEmpty();
        assertThat(Totp.verify(SEED, null, now, 0)).isEmpty();
    }

    @Test
    void base32FollowsRfc4648WithoutPadding() {
        String[][] vectors = {{"", ""}, {"f", "MY"}, {"fo", "MZXQ"}, {"foo", "MZXW6"}, {"foob", "MZXW6YQ"},
                {"fooba", "MZXW6YTB"}, {"foobar", "MZXW6YTBOI"}};
        for (String[] v : vectors) {
            assertThat(Base32.encode(v[0].getBytes(StandardCharsets.US_ASCII))).isEqualTo(v[1]);
            assertThat(new String(Base32.decode(v[1]), StandardCharsets.US_ASCII)).isEqualTo(v[0]);
        }
        assertThat(new String(Base32.decode("mzxw 6ytb-oi======"), StandardCharsets.US_ASCII)).isEqualTo("foobar");
        assertThatThrownBy(() -> Base32.decode("MZ1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void recoveryCodesAndUriAreWhatPeopleAndAppsExpect() {
        assertThat(OtpService.normalizeRecoveryCode(" abcde-fghjk ")).isEqualTo("ABCDEFGHJK");
        assertThat(OtpService.otpauthUri("jean.dupont+admin@example.fr", "foobar".getBytes(StandardCharsets.US_ASCII)))
                .isEqualTo("otpauth://totp/alex-app.fr%3Ajean.dupont%2Badmin%40example.fr?secret=MZXW6YTBOI"
                        + "&issuer=alex-app.fr&algorithm=SHA1&digits=6&period=30");
    }

    @Test
    void secretsOnlyOpenForTheirAccount() {
        OtpSecretBox box = new OtpSecretBox(new fr.alex_app.api.config.AdminMfaProperties(true,
                "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "1", null, null, null, 5, null, null));
        java.util.UUID owner = java.util.UUID.randomUUID();
        byte[] sealed = box.seal(SEED, owner);
        assertThat(box.open(sealed, owner)).isEqualTo(SEED);
        assertThatThrownBy(() -> box.open(sealed, java.util.UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }
}
