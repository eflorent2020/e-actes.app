package app.eactes.api.oauth;

/**
 * An RFC 6749 / RFC 9449 error on the token and revocation endpoints: `{"error": "...", "error_description": "..."}`,
 * status 400. The description never says which check failed in a way that helps an attacker (e.g. "unknown" vs
 * "expired" refresh token): both are `invalid_grant`.
 */
public class OAuthException extends RuntimeException {

    private final String error;

    public OAuthException(String error, String description) {
        super(description);
        this.error = error;
    }

    public static OAuthException invalidGrant() {
        return new OAuthException("invalid_grant", "The grant is invalid, expired or revoked.");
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
}
