package fr.alex_app.api.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import fr.alex_app.api.account.UserRepository;
import fr.alex_app.api.account.UserRepository.User;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.RateLimiter;
import fr.alex_app.api.common.Tokens;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.config.AlexProperties.OAuth.Client;
import fr.alex_app.api.config.AlexProperties.OAuth.Resource;
import fr.alex_app.api.oauth.AuthorizationCodeRepository.Code;
import fr.alex_app.api.oauth.GrantRepository.Grant;
import fr.alex_app.api.oauth.RefreshTokenRepository.RefreshToken;

/**
 * The authorization server for the alex-app.fr clients: authorization code + PKCE S256, refresh token rotation with reuse
 * detection. The desktop app (`alex-desktop`) gets DPoP-bound tokens; MCP assistants (`alex-assistant`: Claude Code / Claudian…, mcp only) get
 * bearer tokens, since it cannot sign a proof per request (AlexProperties.OAuth.Client). Every failure of the token endpoint is `invalid_grant` unless the client needs to
 * act differently (`use_dpop_nonce`, `invalid_target`), and a code or refresh token involved in a failed exchange is
 * burnt. The token methods don't roll back on OAuthException: burning a code and revoking a grant must persist.
 */
@Service
public class OAuthService {

    /**
     * What the consent page shows. `unavailable`: requested resources the account's offer does not include yet: they
     * are approved with the others (the grant lists them) but no token is issued for them until the account has an
     * allowed role, then without a new consent.
     */
    public record Preview(String clientName, List<String> resources, List<String> scopes, List<String> unavailable,
            boolean alreadyConnected) {
    }

    /** `tokenType`: DPoP for a DPoP-bound token, Bearer otherwise. */
    public record IssuedTokens(String accessToken, String refreshToken, String scope, long expiresIn,
            String tokenType) {
    }

    private final AlexProperties.OAuth config;
    private final UserRepository users;
    private final GrantRepository grants;
    private final AuthorizationCodeRepository codes;
    private final RefreshTokenRepository refreshTokens;
    private final AccessTokenIssuer issuer;
    private final RateLimiter limiter;
    private final Clock clock;

    public OAuthService(AlexProperties properties, UserRepository users, GrantRepository grants,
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
    public Preview check(UUID userId, AuthorizationRequest raw) {
        User user = users.findById(userId).orElseThrow(ApiException::unauthenticated);
        Client client = clientOf(raw);
        AuthorizationRequest request = canonical(client, raw);
        List<String> scopes = validate(user, client, request);
        boolean connected = request.dpop_jkt() != null && grants.liveWithKey(userId, request.dpop_jkt(), clock.instant());
        List<String> unavailable = request.resource().stream().distinct().map(config::resource)
                .filter(r -> !allows(r, user.roles())).map(Resource::uri).toList();
        return new Preview(client.name(), request.resource(), scopes, unavailable, connected);
    }

    /** @return the loopback URL the page sends the browser to (code, or error=access_denied) */
    @Transactional
    public String decide(UUID userId, AuthorizationRequest raw, boolean approve, String deviceName) {
        limiter.check("authorize:user:" + userId, 20, Duration.ofMinutes(10));
        User user = users.findById(userId).orElseThrow(ApiException::unauthenticated);
        Client client = clientOf(raw);
        AuthorizationRequest request = canonical(client, raw);
        List<String> scopes = validate(user, client, request);
        UriComponentsBuilder target = UriComponentsBuilder.fromUriString(request.redirect_uri());
        Map<String, String> values;
        if (approve) {
            Instant now = clock.instant();
            String code = codes.create(userId, request, scopes, cleanDeviceName(deviceName, client.name()),
                    now.plus(config.codeTtl()), now);
            target.queryParam("code", "{code}");
            values = Map.of("code", code, "state", request.state(), "iss", config.issuer());
        } else {
            target.queryParam("error", "access_denied");
            values = Map.of("state", request.state(), "iss", config.issuer());
        }
        return target.queryParam("state", "{state}").queryParam("iss", "{iss}")
                .encode().buildAndExpand(values).toUriString();
    }

    private Client clientOf(AuthorizationRequest request) {
        Client client = config.client(request.client_id());
        if (client == null) {
            throw invalidAuthorization("Unknown client.");
        }
        return client;
    }

    /**
     * The request with canonical resource URIs (aliases resolved, duplicates dropped), or the client's default
     * resource when it names none. An unknown URI is kept as is: validate refuses it.
     */
    static AuthorizationRequest canonical(Client client, AuthorizationRequest r, AlexProperties.OAuth config) {
        List<String> named = r.resource() == null || r.resource().isEmpty() ? client.resources().subList(0, 1)
                : r.resource();
        List<String> resources = named.stream().map(uri -> {
            Resource known = config.resource(uri);
            return known == null ? uri : known.uri();
        }).distinct().toList();
        return new AuthorizationRequest(r.response_type(), r.client_id(), r.redirect_uri(), r.code_challenge(),
                r.code_challenge_method(), r.state(), resources, r.scope(), r.dpop_jkt());
    }

    private AuthorizationRequest canonical(Client client, AuthorizationRequest request) {
        return canonical(client, request, config);
    }

    /** Every check of the consent request; never redirects, so a forged link cannot bounce the user anywhere. */
    private List<String> validate(User user, Client client, AuthorizationRequest request) {
        if (client.dpop() && request.dpop_jkt() == null) {
            throw invalidAuthorization("This client must bind its tokens to a DPoP key (dpop_jkt).");
        }
        if (request.redirect_uri().startsWith("http://localhost:") && !client.localhost()) {
            throw invalidAuthorization("Use http://127.0.0.1:<port>/callback.");
        }
        int port = Integer.parseInt(request.redirect_uri().replaceAll("^.*:([0-9]+)/callback$", "$1"));
        if (port < 1 || port > 65535) {
            throw invalidAuthorization("Invalid redirect port.");
        }
        Set<String> allowedScopes = new LinkedHashSet<>();
        boolean anyAllowed = false;
        for (String uri : new LinkedHashSet<>(request.resource())) {
            Resource resource = config.resource(uri);
            if (resource == null || !client.resources().contains(resource.uri())) {
                throw invalidAuthorization("Unknown resource " + uri + ".");
            }
            // a resource the offer does not include yet is approved anyway: roles are checked when a token is issued
            anyAllowed |= allows(resource, user.roles());
            allowedScopes.add(resource.scope());
        }
        if (!anyAllowed) {
            throw new ApiException(HttpStatus.FORBIDDEN, "RESOURCE_NOT_ALLOWED",
                    "Your account does not give access to any of the requested services.");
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
        Client client = config.client(clientId);
        if (client == null || client.dpop() && jkt == null) {
            throw OAuthException.invalidGrant();
        }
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
                && Objects.equals(row.dpopJkt(), jkt);
        if (!valid) {
            codes.burn(row.hash(), now);
            throw OAuthException.invalidGrant();
        }
        User user = users.findById(row.userId()).filter(User::verified).orElse(null);
        Resource target = config.resource(resource == null ? row.resources().get(0) : resource);
        if (user == null || target == null || !row.resources().contains(target.uri()) || !allows(target, user.roles())) {
            codes.burn(row.hash(), now);
            throw user == null ? OAuthException.invalidGrant() : invalidTarget();
        }
        Instant grantExpiry = now.plus(config.grantIdleTtl());
        UUID grantId = grantFor(user, row, jkt, grantExpiry, now);
        codes.consume(row.hash(), grantId, now);
        String refresh = refreshTokens.issue(grantId, earliest(now.plus(config.refreshIdleTtl()), grantExpiry), now);
        return tokens(user, target, row.scopes(), grantId, client, jkt, refresh);
    }

    /**
     * The grant of an approved code. A device that consents again with the same DPoP key (new resource, or the 90-day
     * approval) keeps its grant: same identifier, resources added, full lifetime again, older refresh tokens gone. Its
     * identity is what the backup's keyring certifies (BACKUP-CRYPTO.md §8.1): a new grant would mean pairing again.
     * Clients without a key (assistants) get a new grant each time.
     */
    private UUID grantFor(User user, Code row, String jkt, Instant expiry, Instant now) {
        Grant existing = jkt == null ? null : grants.lockRenewable(user.id(), row.clientId(), jkt).orElse(null);
        if (existing == null) {
            return grants.create(user.id(), row.clientId(), row.deviceName(), jkt, row.resources(), row.scopes(), expiry, now);
        }
        grants.renew(existing.id(), row.deviceName(), row.resources(), row.scopes(), expiry, now);
        refreshTokens.deleteForGrant(existing.id());
        return existing.id();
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
        if (!Objects.equals(grant.dpopJkt(), jkt)) {
            grants.revoke(grant.id(), "KEY_MISMATCH", now); // the token left the device without its key
            throw OAuthException.invalidGrant();
        }
        // from here the device's own key: it may learn why it must sign in again (and whether to erase its vault)
        if (grant.revokedAt() != null) {
            throw grants.wipeRequested(grant.id()) ? OAuthException.invalidGrantWipe()
                    : OAuthException.invalidGrant(revocationReason(grants.revokedReason(grant.id())));
        }
        if (!grant.clientId().equals(clientId)) {
            throw OAuthException.invalidGrant();
        }
        if (!grant.liveAt(now) || !rt.expiresAt().isAfter(now)) {
            throw OAuthException.invalidGrant(OAuthException.Reason.EXPIRED);
        }
        User user = users.findById(grant.userId()).orElseThrow(OAuthException::invalidGrant);
        Client client = config.client(grant.clientId());
        Resource target = config.resource(resource == null ? grant.resources().get(0) : resource);
        if (client == null) {
            throw OAuthException.invalidGrant();
        }
        if (target == null || !grant.resources().contains(target.uri()) || !allows(target, user.roles())) {
            throw invalidTarget(); // the refresh token stays valid for the other resources
        }
        refreshTokens.markUsed(rt.hash(), now);
        // a device in use stays connected: its expiry moves forward at each refresh
        Instant grantExpiry = now.plus(config.grantIdleTtl());
        grants.touch(grant.id(), grantExpiry, now);
        String next = refreshTokens.issue(grant.id(), earliest(now.plus(config.refreshIdleTtl()), grantExpiry), now);
        return tokens(user, target, grant.scopes(), grant.id(), client, jkt, next);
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
        revokeDevice(userId, grantId, false);
    }

    /** @param wipe ask the device to erase its vault if it connects again (backup, best effort) */
    @Transactional
    public void revokeDevice(UUID userId, UUID grantId, boolean wipe) {
        if (!grants.revokeForUser(grantId, userId, "USER", wipe, clock.instant())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such device on this account.");
        }
    }

    private IssuedTokens tokens(User user, Resource target, List<String> grantScopes, UUID grantId, Client client,
            String jkt, String refresh) {
        String scope = grantScopes.contains(target.scope()) ? target.scope() : "";
        String access = issuer.issue(user.id(), user.roles(), target.uri(), scope, grantId, client.id(), jkt);
        return new IssuedTokens(access, refresh, scope, config.accessTokenTtl().toSeconds(),
                jkt == null ? "Bearer" : "DPoP");
    }

    private static boolean allows(Resource resource, List<String> roles) {
        return resource.roles().stream().anyMatch(roles::contains);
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

    /** What the device is told of its revocation (the stored reason, coarsened). (pure, tested) */
    static OAuthException.Reason revocationReason(String stored) {
        if (stored == null) {
            return OAuthException.Reason.REVOKED;
        }
        return switch (stored) {
            case "PASSWORD_CHANGED" -> OAuthException.Reason.PASSWORD_CHANGED;
            case "SIGN_OUT" -> OAuthException.Reason.SIGNED_OUT;
            case "REFRESH_TOKEN_REUSE", "KEY_MISMATCH", "CODE_REUSE" -> OAuthException.Reason.SECURITY;
            default -> OAuthException.Reason.REVOKED; // USER, ADMIN, account deletion…
        };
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
