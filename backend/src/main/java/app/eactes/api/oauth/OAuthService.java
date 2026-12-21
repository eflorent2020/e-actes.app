package app.eactes.api.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import app.eactes.api.account.UserRepository;
import app.eactes.api.account.UserRepository.User;
import app.eactes.api.common.ApiException;
import app.eactes.api.common.RateLimiter;
import app.eactes.api.common.Tokens;
import app.eactes.api.config.EactesProperties;
import app.eactes.api.config.EactesProperties.OAuth.Resource;
import app.eactes.api.oauth.AuthorizationCodeRepository.Code;
import app.eactes.api.oauth.GrantRepository.Grant;
import app.eactes.api.oauth.RefreshTokenRepository.RefreshToken;

/**
 * The authorization server for the desktop app: one client, authorization code + PKCE S256 + DPoP, refresh token
 * rotation with reuse detection. Every failure of the token endpoint is `invalid_grant` unless the client needs to
 * act differently (`use_dpop_nonce`, `invalid_target`), and a code or refresh token involved in a failed exchange is
 * burnt. The token methods don't roll back on OAuthException: burning a code and revoking a grant must persist.
 */
@Service
public class OAuthService {

    public record Preview(String clientName, List<String> resources, List<String> scopes, boolean alreadyConnected) {
    }

    public record IssuedTokens(String accessToken, String refreshToken, String scope, long expiresIn) {
    }

    private final EactesProperties.OAuth config;
    private final UserRepository users;
    private final GrantRepository grants;
    private final AuthorizationCodeRepository codes;
    private final RefreshTokenRepository refreshTokens;
    private final AccessTokenIssuer issuer;
    private final RateLimiter limiter;
    private final Clock clock;

    public OAuthService(EactesProperties properties, UserRepository users, GrantRepository grants,
            AuthorizationCodeRepository codes, RefreshTokenRepository refreshTokens, AccessTokenIssuer issuer,
            RateLimiter limiter, Clock clock) {
        this.config = properties.oauth();
        this.users = users;
        this.grants = grants;
        this.codes = codes;
        this.refreshTokens = refreshTokens;
        this.issuer = issuer;
        this.limiter = limiter;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- consent (website, session cookie)

    @Transactional(readOnly = true)
    public Preview check(UUID userId, AuthorizationRequest request) {
        User user = users.findById(userId).orElseThrow(ApiException::unauthenticated);
        List<String> scopes = validate(user, request);
        return new Preview(config.clientName(), request.resource(), scopes,
                grants.liveWithKey(userId, request.dpop_jkt(), clock.instant()));
    }

    /** @return the loopback URL the page sends the browser to (code, or error=access_denied) */
    @Transactional
    public String decide(UUID userId, AuthorizationRequest request, boolean approve, String deviceName) {
        limiter.check("authorize:user:" + userId, 20, Duration.ofMinutes(10));
        User user = users.findById(userId).orElseThrow(ApiException::unauthenticated);
        List<String> scopes = validate(user, request);
        UriComponentsBuilder target = UriComponentsBuilder.fromUriString(request.redirect_uri());
        Map<String, String> values;
        if (approve) {
            Instant now = clock.instant();
            String code = codes.create(userId, request, scopes, cleanDeviceName(deviceName), now.plus(config.codeTtl()),
                    now);
            target.queryParam("code", "{code}");
            values = Map.of("code", code, "state", request.state(), "iss", config.issuer());
        } else {
            target.queryParam("error", "access_denied");
            values = Map.of("state", request.state(), "iss", config.issuer());
        }
        return target.queryParam("state", "{state}").queryParam("iss", "{iss}")
                .encode().buildAndExpand(values).toUriString();
    }

    /** Every check of the consent request; never redirects, so a forged link cannot bounce the user anywhere. */
    private List<String> validate(User user, AuthorizationRequest request) {
        if (!config.clientId().equals(request.client_id())) {
            throw invalidAuthorization("Unknown client.");
        }
        int port = Integer.parseInt(request.redirect_uri().replaceAll("^.*:([0-9]+)/callback$", "$1"));
        if (port < 1 || port > 65535) {
            throw invalidAuthorization("Invalid redirect port.");
        }
        Set<String> allowedScopes = new LinkedHashSet<>();
        for (String uri : new LinkedHashSet<>(request.resource())) {
            Resource resource = config.resource(uri);
            if (resource == null) {
                throw invalidAuthorization("Unknown resource " + uri + ".");
            }
            if (!allows(resource, user.roles())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "RESOURCE_NOT_ALLOWED",
                        "Your account does not give access to " + uri + ".");
            }
            allowedScopes.add(resource.scope());
        }
        if (request.scope() == null) {
            return List.copyOf(allowedScopes);
        }
        List<String> requested = Arrays.stream(request.scope().split(" ")).distinct().toList();
        if (!allowedScopes.containsAll(requested)) {
            throw invalidAuthorization("A requested scope does not belong to the requested resources.");
        }
        return requested;
    }

    // ---------------------------------------------------------------- token endpoint (desktop app, DPoP)

    @Transactional(noRollbackFor = OAuthException.class)
    public IssuedTokens exchangeCode(String code, String redirectUri, String verifier, String clientId, String resource,
            String jkt) {
        Instant now = clock.instant();
        Code row = codes.lock(code).orElseThrow(OAuthException::invalidGrant);
        if (row.consumedAt() != null) {
            if (row.grantId() != null) {
                grants.revoke(row.grantId(), "CODE_REUSE", now); // RFC 6749 §4.1.2: revoke what it issued
            }
            throw OAuthException.invalidGrant();
        }
        boolean valid = row.expiresAt().isAfter(now)
                && row.clientId().equals(clientId)
                && row.redirectUri().equals(redirectUri)
                && verifier != null && verifier.matches("^[A-Za-z0-9._~-]{43,128}$")
                && Tokens.constantTimeEquals(Tokens.s256(verifier),
                        row.codeChallenge())
                && row.dpopJkt().equals(jkt);
        if (!valid) {
            codes.burn(row.hash(), now);
            throw OAuthException.invalidGrant();
        }
        User user = users.findById(row.userId()).filter(User::verified).orElse(null);
        Resource target = config.resource(resource);
        if (user == null || target == null || !row.resources().contains(resource) || !allows(target, user.roles())) {
            codes.burn(row.hash(), now);
            throw user == null ? OAuthException.invalidGrant() : invalidTarget();
        }
        Instant grantExpiry = now.plus(config.grantMaxTtl());
        UUID grantId = grants.create(user.id(), row.clientId(), row.deviceName(), jkt, row.resources(), row.scopes(),
                grantExpiry, now);
        codes.consume(row.hash(), grantId, now);
        String refresh = refreshTokens.issue(grantId, earliest(now.plus(config.refreshIdleTtl()), grantExpiry), now);
        return tokens(user, target, row.scopes(), grantId, jkt, refresh);
    }

    @Transactional(noRollbackFor = OAuthException.class)
    public IssuedTokens refresh(String token, String clientId, String resource, String jkt) {
        Instant now = clock.instant();
        RefreshToken rt = refreshTokens.lock(token).orElseThrow(OAuthException::invalidGrant);
        Grant grant = grants.lock(rt.grantId()).orElseThrow(OAuthException::invalidGrant);
        if (rt.usedAt() != null) {
            grants.revoke(grant.id(), "REFRESH_TOKEN_REUSE", now); // two parties hold this chain: stop both
            throw OAuthException.invalidGrant();
        }
        if (!grant.dpopJkt().equals(jkt)) {
            grants.revoke(grant.id(), "KEY_MISMATCH", now); // the token left the device without its key
            throw OAuthException.invalidGrant();
        }
        if (!grant.liveAt(now) || !rt.expiresAt().isAfter(now) || !grant.clientId().equals(clientId)) {
            throw OAuthException.invalidGrant();
        }
        User user = users.findById(grant.userId()).orElseThrow(OAuthException::invalidGrant);
        Resource target = config.resource(resource);
        if (target == null || !grant.resources().contains(resource) || !allows(target, user.roles())) {
            throw invalidTarget(); // the refresh token stays valid for the other resources
        }
        refreshTokens.markUsed(rt.hash(), now);
        grants.touch(grant.id(), now);
        String next = refreshTokens.issue(grant.id(), earliest(now.plus(config.refreshIdleTtl()), grant.expiresAt()),
                now);
        return tokens(user, target, grant.scopes(), grant.id(), jkt, next);
    }

    /** RFC 7009: sign-out of the app. Revokes the whole grant; silent for unknown tokens. */
    @Transactional
    public void revoke(String token) {
        refreshTokens.grantOf(token).ifPresent(id -> grants.revoke(id, "SIGN_OUT", clock.instant()));
    }

    // ---------------------------------------------------------------- devices (website)

    @Transactional(readOnly = true)
    public List<Grant> devices(UUID userId) {
        return grants.listForUser(userId);
    }

    @Transactional
    public void revokeDevice(UUID userId, UUID grantId) {
        if (!grants.revokeForUser(grantId, userId, "USER", clock.instant())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such device on this account.");
        }
    }

    private IssuedTokens tokens(User user, Resource target, List<String> grantScopes, UUID grantId, String jkt,
            String refresh) {
        String scope = grantScopes.contains(target.scope()) ? target.scope() : "";
        String access = issuer.issue(user.id(), user.roles(), target.uri(), scope, grantId, jkt);
        return new IssuedTokens(access, refresh, scope, config.accessTokenTtl().toSeconds());
    }

    private static boolean allows(Resource resource, List<String> roles) {
        return resource.roles().stream().anyMatch(roles::contains);
    }

    private String cleanDeviceName(String name) {
        return cleanDeviceName(name, config.clientName());
    }

    /** Control characters removed, trimmed, at most 64 characters; the fallback when nothing is left. */
    static String cleanDeviceName(String name, String fallback) {
        if (name == null) {
            return fallback;
        }
        String clean = name.replaceAll("\\p{Cntrl}", "").strip();
        clean = clean.length() > 64 ? clean.substring(0, 64) : clean;
        return clean.isEmpty() ? fallback : clean;
    }

    private static Instant earliest(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    private static ApiException invalidAuthorization(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_AUTHORIZATION_REQUEST", detail);
    }

    private static OAuthException invalidTarget() {
        return new OAuthException("invalid_target", "This resource is not available with this grant.");
    }
}
