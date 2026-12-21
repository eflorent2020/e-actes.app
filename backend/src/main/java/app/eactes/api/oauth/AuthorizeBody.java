package app.eactes.api.oauth;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** POST /oauth/authorize: the consent decision, with the authorization request it answers (same checks). */
record AuthorizeBody(
        @NotNull @Pattern(regexp = "code") String response_type,
        @NotNull @Size(max = 64) String client_id,
        @NotNull @Pattern(regexp = "^http://(127\\.0\\.0\\.1|\\[::1\\]):[0-9]{1,5}/callback$") String redirect_uri,
        @NotNull @Pattern(regexp = "^[A-Za-z0-9_-]{43}$") String code_challenge,
        @NotNull @Pattern(regexp = "S256") String code_challenge_method,
        @NotNull @Size(min = 22, max = 256) @Pattern(regexp = "^[\\x21-\\x7E]+$") String state,
        @NotEmpty @Size(max = 8) List<@NotNull @Size(max = 255) String> resource,
        @Size(max = 512) @Pattern(regexp = "^[\\x21\\x23-\\x5B\\x5D-\\x7E]+( [\\x21\\x23-\\x5B\\x5D-\\x7E]+)*$") String scope,
        @NotNull @Pattern(regexp = "^[A-Za-z0-9_-]{43}$") String dpop_jkt,
        @NotNull Boolean approve,
        @Size(max = 64) String deviceName) {

    AuthorizationRequest toRequest() {
        return new AuthorizationRequest(response_type, client_id, redirect_uri, code_challenge, code_challenge_method,
                state, resource, scope, dpop_jkt);
    }
}
