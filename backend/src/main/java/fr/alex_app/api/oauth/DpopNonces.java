package fr.alex_app.api.oauth;

import java.nio.ByteBuffer;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * Server nonces for DPoP proofs (RFC 9449 §8). Stateless: nonce = base64url(issued-at seconds || HMAC-SHA256 of it,
 * truncated to 128 bits) under a random key that lives in memory. A proof must carry a nonce issued less than 5
 * minutes ago, which bounds how long any captured proof could be replayed even before the jti check.
 */
@Component
public class DpopNonces {

    static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final int MAC_BYTES = 16;

    private final Clock clock;
    private final byte[] key = new byte[32];

    public DpopNonces(Clock clock) {
        this.clock = clock;
        new SecureRandom().nextBytes(key);
    }

    public String issue() {
        long issuedAt = clock.instant().getEpochSecond();
        byte[] time = ByteBuffer.allocate(Long.BYTES).putLong(issuedAt).array();
        byte[] nonce = ByteBuffer.allocate(Long.BYTES + MAC_BYTES).put(time).put(mac(time)).array();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(nonce);
    }

    public boolean valid(String nonce) {
        if (nonce == null || nonce.length() > 64) {
            return false;
        }
        byte[] raw;
        try {
            raw = Base64.getUrlDecoder().decode(nonce);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (raw.length != Long.BYTES + MAC_BYTES) {
            return false;
        }
        byte[] time = Arrays.copyOfRange(raw, 0, Long.BYTES);
        if (!MessageDigest.isEqual(mac(time), Arrays.copyOfRange(raw, Long.BYTES, raw.length))) {
            return false;
        }
        long age = clock.instant().getEpochSecond() - ByteBuffer.wrap(time).getLong();
        return age >= -60 && age <= LIFETIME.toSeconds();
    }

    private byte[] mac(byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Arrays.copyOf(mac.doFinal(data), MAC_BYTES);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }
}
