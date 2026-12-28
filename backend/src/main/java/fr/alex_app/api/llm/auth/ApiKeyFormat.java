package fr.alex_app.api.llm.auth;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/**
 * `alx_<43 base64url characters>_<6 base62 characters>` (CONCEPTION-model-router.md §9.4): 256 random bits and a
 * CRC32 checksum, so leaked keys are recognisable by secret scanners and a typo is refused without a database
 * lookup.
 */
public final class ApiKeyFormat {

    private static final Pattern FORMAT = Pattern.compile("^alx_[A-Za-z0-9_-]{43}_[0-9A-Za-z]{6}$");
    private static final String BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final SecureRandom RANDOM = new SecureRandom();

    private ApiKeyFormat() {
    }

    public static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String body = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return "alx_" + body + "_" + checksum(body);
    }

    /** Shape and checksum. (pure, tested) */
    public static boolean wellFormed(String key) {
        if (key == null || !FORMAT.matcher(key).matches()) {
            return false;
        }
        String body = key.substring(4, 47);
        return checksum(body).equals(key.substring(48));
    }

    /** What the user sees of a key: `alx_` and its first 4 characters. */
    public static String prefix(String key) {
        return key.substring(0, 8);
    }

    static String checksum(String body) {
        CRC32 crc = new CRC32();
        crc.update(body.getBytes(StandardCharsets.US_ASCII));
        long v = crc.getValue();
        char[] out = new char[6];
        for (int i = 5; i >= 0; i--) {
            out[i] = BASE62.charAt((int) (v % 62));
            v /= 62;
        }
        return new String(out);
    }
}
