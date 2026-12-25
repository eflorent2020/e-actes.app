package fr.alex_app.api.oauth;

/**
 * An RFC 6749 / RFC 9449 error on the token and revocation endpoints: `{"error": "...", "error_description": "..."}`,
 * status 400. The description never says which check failed in a way that helps an attacker (e.g. "unknown" vs
 * "expired" refresh token): both are `invalid_grant`.
 */
public class OAuthException extends RuntimeException {

    private final String error;
    private final boolean wipe;

    public OAuthException(String error, String description) {
        this(error, description, false);
    }

    private OAuthException(String error, String description, boolean wipe) {
        super(description);
        this.error = error;
        this.wipe = wipe;
    }

    public static OAuthException invalidGrant() {
        return new OAuthException("invalid_grant", "The grant is invalid, expired or revoked.");
    }

    /**
     * A revoked device asked to erase its vault (backup, plugin's BACKUP-SPEC.md §7.7): told on its refresh, after
     * its DPoP key was checked, since its access token expires within minutes. Extra member `eactes_wipe`.
     */
    public static OAuthException invalidGrantWipe() {
        return new OAuthException("invalid_grant", "The grant was revoked.", true);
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
}
