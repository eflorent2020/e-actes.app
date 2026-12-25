package fr.alex_app.api.oauth;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.common.RateLimiter;
import fr.alex_app.api.config.EactesProperties;
import fr.alex_app.api.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/** OAuth 2.0 for the desktop app (openapi.yaml tag "Desktop app"). */
@RestController
@RequestMapping("/oauth")
class OAuthController {

    private final OAuthService oauth;
    private final DpopVerifier dpop;
    private final DpopNonces nonces;
    private final RateLimiter limiter;
    private final EactesProperties.OAuth config;

    OAuthController(OAuthService oauth, DpopVerifier dpop, DpopNonces nonces, RateLimiter limiter,
            EactesProperties properties) {
        this.oauth = oauth;
        this.dpop = dpop;
        this.nonces = nonces;
        this.limiter = limiter;
        this.config = properties.oauth();
    }

    @PostMapping("/authorize/check")
    OAuthService.Preview check(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody AuthorizationRequest body) {
        return oauth.check(user.id(), body);
    }

    /** Body: the AuthorizationRequest fields plus `approve` and `deviceName` (openapi.yaml), flattened. */
    @PostMapping("/authorize")
    Map<String, String> authorize(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody AuthorizeBody body) {
        String redirect = oauth.decide(user.id(), body.toRequest(), body.approve(), body.deviceName());
        return Map.of("redirectTo", redirect);
    }

    @PostMapping(value = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ResponseEntity<Map<String, Object>> token(HttpServletRequest request) {
        limiter.check("token:ip:" + request.getRemoteAddr(), 60, Duration.ofMinutes(1));
        Map<String, String> form = singleValuedBody(request);
        String clientId = required(form, "client_id");
        EactesProperties.OAuth.Client client = config.client(clientId);
        if (client == null) {
            throw new OAuthException("invalid_client", "Unknown client.");
        }
        // DPoP client: a proof on every request (a missing one fails here). Bearer client: a proof binds only if sent.
        String proof = singleHeader(request, "DPoP");
        String jkt = client.dpop() || proof != null ? dpop.verify(proof, "POST", config.tokenEndpoint()) : null;
        // `resource` (RFC 8707): the desktop app always names one; an MCP assistant may not (then the grant's first one)
        String resource = optional(form, "resource");
        OAuthService.IssuedTokens tokens = switch (required(form, "grant_type")) {
            case "authorization_code" -> oauth.exchangeCode(required(form, "code"), required(form, "redirect_uri"),
                    required(form, "code_verifier"), clientId, resource, jkt);
            case "refresh_token" -> oauth.refresh(required(form, "refresh_token"), clientId, resource, jkt);
            default -> throw new OAuthException("unsupported_grant_type", "Use authorization_code or refresh_token.");
        };
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access_token", tokens.accessToken());
        body.put("token_type", tokens.tokenType());
        body.put("expires_in", tokens.expiresIn());
        body.put("refresh_token", tokens.refreshToken());
        body.put("scope", tokens.scope());
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header("DPoP-Nonce", nonces.issue())
                .body(body);
    }

    @PostMapping(value = "/revoke", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ResponseEntity<Void> revoke(HttpServletRequest request) {
        limiter.check("revoke:ip:" + request.getRemoteAddr(), 30, Duration.ofMinutes(1));
        Map<String, String> form = singleValuedBody(request);
        if (config.client(form.get("client_id")) == null) {
            throw new OAuthException("invalid_client", "Unknown client.");
        }
        oauth.revoke(form.get("token"));
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    /** RFC 6749 §3.2: parameters in the body only, each at most once. */
    private static Map<String, String> singleValuedBody(HttpServletRequest request) {
        if (request.getQueryString() != null) {
            throw OAuthException.invalidRequest("Parameters belong in the request body.");
        }
        Map<String, String> form = new LinkedHashMap<>();
        for (Map.Entry<String, String[]> entry : request.getParameterMap().entrySet()) {
            if (entry.getValue().length != 1) {
                throw OAuthException.invalidRequest("Parameter " + entry.getKey() + " is repeated.");
            }
            form.put(entry.getKey(), entry.getValue()[0]);
        }
        return form;
    }

    private static String singleHeader(HttpServletRequest request, String name) {
        List<String> values = Collections.list(request.getHeaders(name));
        return values.size() == 1 ? values.get(0) : null;
    }

    private static String optional(Map<String, String> form, String name) {
        String value = form.get(name);
        if (value != null && value.length() > 2048) {
            throw OAuthException.invalidRequest("Parameter " + name + " is too long.");
        }
        return value == null || value.isEmpty() ? null : value;
    }

    private static String required(Map<String, String> form, String name) {
        String value = form.get(name);
        if (value == null || value.isEmpty() || value.length() > 2048) {
            throw OAuthException.invalidRequest("Missing parameter " + name + ".");
        }
        return value;
    }
}
