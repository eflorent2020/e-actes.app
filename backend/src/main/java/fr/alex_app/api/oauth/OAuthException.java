package fr.alex_app.api.oauth;

/**
 * An RFC 6749 / RFC 9449 error on the token and revocation endpoints: `{"error": "...", "error_description": "..."}`,
 * status 400. The description never says which check failed in a way that helps an attacker (e.g. "unknown" vs
 * "expired" refresh token): both are `invalid_grant`. Only a device that proved its own key (DPoP) learns why its
 * grant ended (extra member `alex_reason`), so that it tells its user what to do.
 */
public class OAuthException extends RuntimeException {

    /** Why a device must sign in again, as told to that device only (`alex_reason`). */
    public enum Reason {
        /** Unused too long (refresh token or device expired). */
        EXPIRED,
        /** Removed from the account (devices page, administrator, account deleted). */
        REVOKED,
        /** The account's password changed: every device signs in again. */
        PASSWORD_CHANGED,
        /** Signed out from this device. */
        SIGNED_OUT,
        /** Stopped for safety (a copied refresh token or key). */
        SECURITY;

        public String code() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private final String error;
    private final boolean wipe;
    private final Reason reason;

    public OAuthException(String error, String description) {
        this(error, description, false, null);
    }

    private OAuthException(String error, String description, boolean wipe, Reason reason) {
        super(description);
        this.error = error;
        this.wipe = wipe;
        this.reason = reason;
    }

    public static OAuthException invalidGrant() {
        return new OAuthException("invalid_grant", "The grant is invalid, expired or revoked.");
    }

    /** To the device's own key: why it must sign in again. */
    public static OAuthException invalidGrant(Reason reason) {
        return new OAuthException("invalid_grant", "The grant is invalid, expired or revoked.", false, reason);
    }

    /**
     * A revoked device asked to erase its vault (backup, plugin's BACKUP-SPEC.md §7.7): told on its refresh, after
     * its DPoP key was checked, since its access token expires within minutes. Extra member `alex_wipe`.
     */
    public static OAuthException invalidGrantWipe() {
        return new OAuthException("invalid_grant", "The grant was revoked.", true, Reason.REVOKED);
    }

    public static OAuthException invalidRequest(String description) {
        return new OAuthException("invalid_request", description);
    }

    public static OAuthException invalidProof(String description) {
        return new OAuthException("invalid_dpop_proof", description);
    }

    public static OAuthException useNonce() {
        return new OAuthException("use_dpop_nonce", "Authorization server requires nonce in DPoP proof.");
    }

    public String error() {
        return error;
    }

    public boolean wipe() {
        return wipe;
    }

    /** Null unless told to the device's own key. */
    public Reason reason() {
        return reason;
    }
}
