package fr.alex_app.api.llm.auth;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.web.filter.OncePerRequestFilter;

import fr.alex_app.api.common.Tokens;
import fr.alex_app.api.llm.OpenAiErrors;
import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * `Authorization: Bearer alx_…` on /llm/v1/** (CONCEPTION-model-router.md §9.4): format and checksum, SHA-256
 * lookup, then revoked / expired / unverified account / suspended / no LLM_ROUTER role. A key in the URL is refused.
 * Lookups are cached 30 seconds; a revocation empties the cache (ApiKeyService).
 */
public class LlmKeyFilter extends OncePerRequestFilter {

    private record Cached(ApiKeyRepository.Caller caller, Instant until) {
    }

    private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();

    private final ApiKeyRepository keys;
    private final JsonMapper json;
    private final Clock clock;

    public LlmKeyFilter(ApiKeyRepository keys, JsonMapper json, Clock clock) {
        this.keys = keys;
        this.json = json;
        this.clock = clock;
    }

    /** After any revocation or role change: every key is looked up again. */
    public static void evictAll() {
        CACHE.clear();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            request.setAttribute(LlmCaller.ATTRIBUTE, authenticate(request));
        } catch (OpenAiException e) {
            OpenAiErrors.write(response, json, e);
            return;
        }
        chain.doFilter(request, response);
    }

    private LlmCaller authenticate(HttpServletRequest request) {
        String query = request.getQueryString();
        if (query != null && (query.contains("api_key") || query.contains("alx_"))) {
            throw OpenAiErrors.invalidRequest("Send the API key in the Authorization header, never in the URL.");
        }
        String header = request.getHeader("Authorization");
        String key = header != null && header.startsWith("Bearer ") ? header.substring(7).strip() : null;
        if (!ApiKeyFormat.wellFormed(key)) {
            throw OpenAiErrors.invalidApiKey();
        }
        Instant now = clock.instant();
        byte[] hash = Tokens.hash(key);
        String id = HexFormat.of().formatHex(hash);
        Cached cached = CACHE.get(id);
        ApiKeyRepository.Caller caller;
        if (cached != null && cached.until().isAfter(now)) {
            caller = cached.caller();
        } else {
            caller = keys.findByHash(hash).orElseThrow(OpenAiErrors::invalidApiKey);
            CACHE.put(id, new Cached(caller, now.plusSeconds(30)));
        }
        if (!caller.key().liveAt(now) || !caller.verified()) {
            throw OpenAiErrors.invalidApiKey();
        }
        if (caller.suspended()) {
            throw new OpenAiException(org.springframework.http.HttpStatus.FORBIDDEN, "account_suspended",
                    "invalid_request_error", "This account's AI access is suspended.", false, null);
        }
        if (!caller.roles().contains("LLM_ROUTER")) {
            throw OpenAiErrors.accessRequired();
        }
        keys.touch(caller.key().id(), now);
        var k = caller.key();
        return new LlmCaller(k.userId(), caller.email(), caller.roles(), k.id(), k.kind(), k.grantId(),
                k.monthlyBudgetMicroEur(), k.allowedRoutes(), k.name(), k.prefix());
    }
}
