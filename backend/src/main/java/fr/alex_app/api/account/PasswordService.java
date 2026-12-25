package fr.alex_app.api.account;

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;

import fr.alex_app.api.common.ApiException;

/**
 * Argon2id with the OWASP baseline (19 MiB, 2 iterations, 1 lane): about 50 ms and 19 MiB per hash, which the
 * 384 MB container absorbs with the rate limits in front. Policy per NIST SP 800-63B: length, no composition rules.
 */
@Service
public class PasswordService {

    static final int MIN_LENGTH = 12;
    static final int MAX_LENGTH = 128;

    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);
    /** Verified against when the account does not exist, so the answer takes the same time either way. */
    private final String dummyHash = encoder.encode("timing-equalizer-not-a-password");

    public String hash(String raw) {
        return encoder.encode(raw);
    }

    public boolean matches(String raw, String hash) {
        return raw != null && encoder.matches(raw, hash);
    }

    /** Burns the same time as a real verification (unknown account, locked account). */
    public void matchDummy(String raw) {
        encoder.matches(raw == null ? "" : raw, dummyHash);
    }

    /** True when the stored hash uses weaker parameters than the current ones (rehash at the next login). */
    public boolean needsRehash(String hash) {
        return encoder.upgradeEncoding(hash);
    }

    /** The policy beyond what the request schema checks: length in characters (code points), not the email. */
    public void checkPolicy(String field, String raw, String email) {
        int length = raw.codePointCount(0, raw.length());
        if (length < MIN_LENGTH) {
            throw ApiException.validation(field, "TOO_SHORT", "At least " + MIN_LENGTH + " characters.");
        }
        if (length > MAX_LENGTH) {
            throw ApiException.validation(field, "TOO_LONG", "At most " + MAX_LENGTH + " characters.");
        }
        if (raw.strip().equalsIgnoreCase(email)) {
            throw ApiException.validation(field, "SAME_AS_EMAIL", "The password cannot be your email address.");
        }
    }
}
