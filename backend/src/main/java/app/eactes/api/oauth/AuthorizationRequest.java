package app.eactes.api.oauth;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The query parameters the desktop app puts on https://www.e-actes.app/autoriser, relayed as JSON by that page
 * (openapi.yaml AuthorizationRequest). Field names are the OAuth parameter names.
 */
public record AuthorizationRequest(
        @NotNull @Pattern(regexp = "code") String response_type,
        @NotNull @Size(max = 64) String client_id,
        /** Loopback only, any port (RFC 8252 §7.3); `localhost` is refused, it can resolve elsewhere. */
        @NotNull @Pattern(regexp = "^http://(127\\.0\\.0\\.1|\\[::1\\]):[0-9]{1,5}/callback$") String redirect_uri,
        @NotNull @Pattern(regexp = "^[A-Za-z0-9_-]{43}$") String code_challenge,
        @NotNull @Pattern(regexp = "S256") String code_challenge_method,
        @NotNull @Size(min = 22, max = 256) @Pattern(regexp = "^[\\x21-\\x7E]+$") String state,
        @NotEmpty @Size(max = 8) List<@NotNull @Size(max = 255) String> resource,
        @Size(max = 512) @Pattern(regexp = "^[\\x21\\x23-\\x5B\\x5D-\\x7E]+( [\\x21\\x23-\\x5B\\x5D-\\x7E]+)*$") String scope,
        @NotNull @Pattern(regexp = "^[A-Za-z0-9_-]{43}$") String dpop_jkt) {
}
