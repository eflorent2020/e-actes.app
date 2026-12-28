package fr.alex_app.api.security;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The logged-in user of a request (from the session cookie). The second-factor fields only matter for
 * administrators (CONCEPTION-admin-otp.md): when the session's TOTP was last checked, whether the user has one.
 */
public record AuthUser(UUID id, String email, List<String> roles, long sessionId, Instant mfaVerifiedAt,
        Instant mfaStepUpAt, boolean otpActive) {

    public boolean admin() {
        return roles.contains("ADMIN");
    }

    /** An administrator with a second factor whose session has not passed it yet: almost everything is closed. */
    public boolean mfaPending() {
        return admin() && otpActive && mfaVerifiedAt == null;
    }
}
