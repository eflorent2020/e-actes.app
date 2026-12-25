package fr.alex_app.api.oauth;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.config.EactesProperties;

/** Public metadata (RFC 8414) and the access token signing keys (JWKS), read by the app and by ocr / mcp. */
@RestController
class DiscoveryController {

    private static final MediaType JWK_SET = MediaType.parseMediaType("application/jwk-set+json");

    private final SigningKeys keys;
    private final EactesProperties.OAuth config;

    DiscoveryController(SigningKeys keys, EactesProperties properties) {
        this.keys = keys;
        this.config = properties.oauth();
    }

    @GetMapping("/.well-known/oauth-authorization-server")
    ResponseEntity<Map<String, Object>> metadata() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("issuer", config.issuer());
        body.put("authorization_endpoint", config.authorizationEndpoint());
        body.put("token_endpoint", config.tokenEndpoint());
        body.put("revocation_endpoint", config.issuer() + "/oauth/revoke");
        body.put("jwks_uri", config.issuer() + "/.well-known/jwks.json");
        body.put("response_types_supported", List.of("code"));
        body.put("grant_types_supported", List.of("authorization_code", "refresh_token"));
        body.put("code_challenge_methods_supported", List.of("S256"));
        body.put("token_endpoint_auth_methods_supported", List.of("none"));
        body.put("revocation_endpoint_auth_methods_supported", List.of("none"));
        body.put("dpop_signing_alg_values_supported", List.of("ES256"));
        body.put("authorization_response_iss_parameter_supported", true);
        body.put("scopes_supported", config.resources().stream().map(EactesProperties.OAuth.Resource::scope).toList());
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofHours(1)).cachePublic())
                .body(body);
    }

    @GetMapping("/.well-known/jwks.json")
    ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(10)).cachePublic())
                .contentType(JWK_SET)
                .body(keys.publicJwks().toJSONObject(true));
    }
}
