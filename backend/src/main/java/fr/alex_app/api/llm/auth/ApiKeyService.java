package fr.alex_app.api.llm.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.UserRepository;
import fr.alex_app.api.billing.entitlement.RoleSync;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.RateLimiter;
import fr.alex_app.api.common.Tokens;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.llm.LlmSettings;
import fr.alex_app.api.llm.auth.ApiKeyRepository.ApiKey;
import fr.alex_app.api.llm.auth.ApiKeyRepository.Kind;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;
import fr.alex_app.api.oauth.GrantRepository;

/**
 * The router's API keys (CONCEPTION-model-router.md §9.4, §19.3): personal keys created on the site and shown once,
 * device keys created by the plugin through its DPoP session and never shown, bound to the device (grant) and
 * revoked with it.
 */
@Service
public class ApiKeyService {

    /** A key just created: the only time its value exists outside the caller. */
    public record Created(UUID id, String key, String prefix, Instant expiresAt) {
    }

    public record DeviceStatus(boolean exists, String prefix, Instant expiresAt, Instant rotateAfter) {
    }

    public record PersonalRequest(String name, Integer expiresInDays, Long monthlyBudgetMicroEur,
            List<String> allowedRoutes) {
    }

    private static final List<Integer> EXPIRIES = List.of(30, 90, 365);

    private final ApiKeyRepository keys;
    private final UserRepository users;
    private final AppSettings settings;
    private final Outbox outbox;
    private final RateLimiter limiter;
    private final AlexProperties properties;
    private final Clock clock;

    public ApiKeyService(ApiKeyRepository keys, UserRepository users, AppSettings settings, Outbox outbox,
            RateLimiter limiter, AlexProperties properties, Clock clock) {
        this.keys = keys;
        this.users = users;
        this.settings = settings;
        this.outbox = outbox;
        this.limiter = limiter;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ApiKey> list(UUID userId) {
        return keys.forUser(userId);
    }

    @Transactional
    public Created createPersonal(UUID userId, List<String> roles, PersonalRequest r) {
        requireRouter(roles);
        String name = name(r.name());
        int days = r.expiresInDays() == null ? 90 : r.expiresInDays();
        if (!EXPIRIES.contains(days)) {
            throw ApiException.validation("expiresInDays", "INVALID", "30, 90 or 365 days.");
        }
        checkLimits(r.monthlyBudgetMicroEur());
        Instant now = clock.instant();
        requireRoom(userId, now);
        limiter.check("llm-key:user:" + userId, 20, Duration.ofHours(1));
        String key = ApiKeyFormat.generate();
        UUID id = UUID.randomUUID();
        Instant expires = now.plus(Duration.ofDays(days));
        keys.insert(id, userId, name, Tokens.hash(key), ApiKeyFormat.prefix(key), Kind.PERSONAL, null, null,
                r.monthlyBudgetMicroEur(), r.allowedRoutes(), expires, now);
        UserRepository.User user = users.findById(userId).orElseThrow();
        outbox.enqueue(userId, user.email(), Template.LLM_KEY_CREATED, user.locale(),
                Map.of("name", name, "prefix", ApiKeyFormat.prefix(key),
                        "link", properties.publicUrl().resolve("/compte/assistant-ia").toString()), now);
        return new Created(id, key, ApiKeyFormat.prefix(key), expires);
    }

    @Transactional
    public ApiKey update(UUID userId, UUID keyId, PersonalRequest r) {
        ApiKey k = keys.find(userId, keyId).orElseThrow(ApiKeyService::notFound);
        checkLimits(r.monthlyBudgetMicroEur());
        keys.update(keyId, r.name() == null ? k.name() : name(r.name()),
                r.monthlyBudgetMicroEur() != null ? r.monthlyBudgetMicroEur() : k.monthlyBudgetMicroEur(),
                r.allowedRoutes() != null ? r.allowedRoutes() : k.allowedRoutes());
        LlmKeyFilter.evictAll();
        return keys.find(userId, keyId).orElseThrow();
    }

    @Transactional
    public void revoke(UUID userId, UUID keyId, String reason) {
        keys.find(userId, keyId).orElseThrow(ApiKeyService::notFound);
        keys.revoke(keyId, reason, clock.instant());
        LlmKeyFilter.evictAll();
    }

    // --- device keys (§19.3)

    @Transactional(readOnly = true)
    public DeviceStatus deviceStatus(UUID grantId) {
        List<ApiKey> live = keys.forGrant(grantId, clock.instant());
        if (live.isEmpty()) {
            return new DeviceStatus(false, null, null, null);
        }
        ApiKey k = live.get(0);
        return new DeviceStatus(true, k.prefix(), k.expiresAt(), k.expiresAt().minus(Duration.ofDays(14)));
    }

    /** Creates the device's key, or rotates it: the previous one keeps working `rotation-overlap`. */
    @Transactional
    public Created createOrRotateDevice(UUID userId, List<String> roles, UUID grantId, String deviceName) {
        requireRouter(roles);
        limiter.check("llm-device-key:" + grantId, 5, Duration.ofHours(1));
        Instant now = clock.instant();
        List<ApiKey> live = keys.forGrant(grantId, now);
        if (live.isEmpty()) {
            requireRoom(userId, now);
        }
        String key = ApiKeyFormat.generate();
        UUID id = UUID.randomUUID();
        Instant expires = now.plus(settings.duration(LlmSettings.DEVICE_KEY_TTL));
        Instant overlapEnd = now.plus(settings.duration(LlmSettings.DEVICE_KEY_OVERLAP));
        UUID replaces = live.isEmpty() ? null : live.get(0).id();
        for (ApiKey old : live) {
            keys.shortenExpiry(old.id(), overlapEnd);
        }
        keys.insert(id, userId, name(deviceName == null ? "Appareil" : deviceName), Tokens.hash(key),
                ApiKeyFormat.prefix(key), Kind.DEVICE, grantId, replaces, null, null, expires, now);
        LlmKeyFilter.evictAll();
        return new Created(id, key, ApiKeyFormat.prefix(key), expires);
    }

    @Transactional
    public void revokeDevice(UUID grantId) {
        keys.revokeGrant(grantId, "USER", clock.instant());
        LlmKeyFilter.evictAll();
    }

    /** The device was revoked (sign-out, site, password change): its key goes with it, same transaction. */
    @EventListener
    public void onGrantRevoked(GrantRepository.Revoked e) {
        keys.revokeGrant(e.grantId(), "DEVICE_REVOKED", clock.instant());
        LlmKeyFilter.evictAll();
    }

    /** A managed role changed: cached lookups carry the roles. */
    @EventListener
    public void onRoleChanged(RoleSync.RoleChanged e) {
        LlmKeyFilter.evictAll();
    }

    private void requireRoom(UUID userId, Instant now) {
        if (keys.activeCount(userId, now) >= settings.number(LlmSettings.KEYS_MAX_ACTIVE)) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_KEYS", "Revoke a key first.");
        }
    }

    private static void requireRouter(List<String> roles) {
        if (!roles.contains("LLM_ROUTER")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "LLM_ACCESS_REQUIRED",
                    "This account has no AI subscription: use your own provider key (BYOK) or subscribe.");
        }
    }

    private static void checkLimits(Long budget) {
        if (budget != null && budget < 0) {
            throw ApiException.validation("monthlyBudgetMicroEur", "OUT_OF_BOUNDS", "≥ 0.");
        }
    }

    private static String name(String raw) {
        if (raw == null || raw.isBlank() || raw.strip().length() > 64) {
            throw ApiException.validation("name", "INVALID", "1 to 64 characters.");
        }
        return raw.strip();
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such key.");
    }
}
