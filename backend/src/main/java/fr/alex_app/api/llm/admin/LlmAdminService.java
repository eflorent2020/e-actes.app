package fr.alex_app.api.llm.admin;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.llm.config.LlmConfig.FxRate;
import fr.alex_app.api.llm.config.LlmConfig.KeyStrategy;
import fr.alex_app.api.llm.config.LlmConfig.Model;
import fr.alex_app.api.llm.config.LlmConfig.Plan;
import fr.alex_app.api.llm.config.LlmConfig.Provider;
import fr.alex_app.api.llm.config.LlmConfig.ProviderKey;
import fr.alex_app.api.llm.config.LlmConfig.Region;
import fr.alex_app.api.llm.config.LlmConfigRepository;
import fr.alex_app.api.llm.config.LlmSecretBox;
import fr.alex_app.api.llm.config.ProviderProbe;
import fr.alex_app.api.llm.config.UpstreamUrlGuard;
import fr.alex_app.api.llm.pricing.Pricing;
import fr.alex_app.api.llm.proxy.RequestSanitizer;

/**
 * The router's configuration as admins write it (CONCEPTION-model-router.md §5.4): every write is validated before
 * anything is stored, recorded in admin_event, and never returns a secret.
 */
@Service
public class LlmAdminService {

    static final Set<String> EFFORTS = Set.of("none", "minimal", "low", "medium", "high", "xhigh");
    private static final Pattern CODE = Pattern.compile("^[a-z0-9][a-z0-9-]{1,63}$");
    private static final Pattern ROUTE = Pattern.compile("^[a-z0-9][a-z0-9.-]{1,63}$");
    private static final Pattern COUNTRY = Pattern.compile("^[A-Z]{2}$");
    /** Parameters the client controls or the router sets itself: a route may not force them. */
    private static final Set<String> RESERVED_PARAMS = Set.of("model", "messages", "stream", "stream_options", "n",
            "user", "tools", "tool_choice");

    // --- requests (PATCH: null = unchanged)

    public record ProviderRequest(String code, String displayName, String legalEntity, String country, Region region,
            String dataRetention, String baseUrl, KeyStrategy keyStrategy, String priceCurrency,
            Integer timeoutHeadersSeconds, Integer timeoutFirstByteSeconds, Integer timeoutIdleSeconds,
            Boolean enabled, String dialect) {
    }

    public record KeyRequest(String label, String secret, Integer priority, Integer rpmLimit, Boolean enabled) {
    }

    public record ModelRequest(String routeId, String displayName, String description, UUID providerId,
            String upstreamModel, String recommendedReasoningEffort, List<String> allowedReasoningEfforts,
            Integer maxOutputTokens, Integer contextWindow, Map<String, Object> extraParams, Long costInput,
            Long costCachedInput, Long costOutput, Integer marginBp, Long minChargeMicroEur, List<String> allowedPlans,
            Integer priority, Boolean failoverTarget, Boolean enabled) {
    }

    public record PlanRequest(String code, String displayName, Long monthlyBudgetMicroEur, Integer priceFactorBp,
            Integer requestsPerMinute, Integer concurrentStreams, Integer maxRequestBytes, Boolean euOnly,
            List<Integer> alertThresholds) {
    }

    public record FxRequest(String currency, Instant validFrom, Long eurPerUnitMicro) {
    }

    // --- views

    public record ProviderView(Provider provider, int activeKeys) {
    }

    public record ModelView(Model model, String providerCode, String priceCurrency, Long fxMicroEurPerUnit,
            Map<String, BigDecimal> customerEurPerMtok) {
    }

    public record PlanPrice(String plan, int priceFactorBp, Map<String, BigDecimal> customerEurPerMtok,
            boolean sellsAtLoss) {
    }

    public record PricePreview(String routeId, String priceCurrency, Long fxMicroEurPerUnit, long costInput,
            long costCachedInput, long costOutput, int marginBp, long minChargeMicroEur,
            Map<String, BigDecimal> customerEurPerMtok, List<PlanPrice> byPlan) {
    }

    public record KeyTest(UUID keyId, String label, ProviderProbe.Result result) {
    }

    private final LlmConfigRepository config;
    private final LlmSecretBox box;
    private final UpstreamUrlGuard guard;
    private final ProviderProbe probe;
    private final AdminEvents events;
    private final Clock clock;

    public LlmAdminService(LlmConfigRepository config, LlmSecretBox box, UpstreamUrlGuard guard, ProviderProbe probe,
            AdminEvents events, Clock clock) {
        this.config = config;
        this.box = box;
        this.guard = guard;
        this.probe = probe;
        this.events = events;
        this.clock = clock;
    }

    // ================= providers

    @Transactional(readOnly = true)
    public List<ProviderView> providers() {
        return config.providers().stream().map(p -> new ProviderView(p, config.activeKeyCount(p.id()))).toList();
    }

    @Transactional(readOnly = true)
    public ProviderView provider(UUID id) {
        Provider p = findProvider(id);
        return new ProviderView(p, config.activeKeyCount(id));
    }

    @Transactional
    public ProviderView createProvider(UUID admin, ProviderRequest r) {
        Provider p = new Provider(null, r.code(), r.displayName(), r.legalEntity(), r.country(), r.region(),
                r.dataRetention(), or(r.dialect(), RequestSanitizer.OPENAI), r.baseUrl(), or(r.keyStrategy(), KeyStrategy.PRIORITY), true,
                or(r.priceCurrency(), "EUR"), or(r.timeoutHeadersSeconds(), 20), or(r.timeoutFirstByteSeconds(), 300),
                or(r.timeoutIdleSeconds(), 120), false, null, null);
        validateProvider(p, true);
        Instant now = clock.instant();
        UUID id;
        try {
            id = config.insertProvider(p, now);
        } catch (DuplicateKeyException e) {
            throw conflict("ALREADY_EXISTS", "A provider already has this code.");
        }
        events.record(admin, "llm-provider:" + id, "PROVIDER_CREATED", Map.of("code", p.code()), now);
        return provider(id);
    }

    @Transactional
    public ProviderView updateProvider(UUID admin, UUID id, ProviderRequest r) {
        Provider old = findProvider(id);
        Provider p = new Provider(id, old.code(), or(r.displayName(), old.displayName()),
                or(r.legalEntity(), old.legalEntity()), or(r.country(), old.country()), or(r.region(), old.region()),
                r.dataRetention() != null ? r.dataRetention() : old.dataRetention(), or(r.dialect(), old.dialect()),
                or(r.baseUrl(), old.baseUrl()), or(r.keyStrategy(), old.keyStrategy()), old.supportsStreamUsage(),
                or(r.priceCurrency(), old.priceCurrency()), or(r.timeoutHeadersSeconds(), old.timeoutHeadersSeconds()),
                or(r.timeoutFirstByteSeconds(), old.timeoutFirstByteSeconds()),
                or(r.timeoutIdleSeconds(), old.timeoutIdleSeconds()), or(r.enabled(), old.enabled()), old.createdAt(),
                old.updatedAt());
        validateProvider(p, false);
        if (p.enabled() && config.activeKeyCount(id) == 0) {
            throw conflict("PROVIDER_HAS_NO_KEY", "Add an active key before enabling the provider.");
        }
        Instant now = clock.instant();
        config.updateProvider(p, now);
        events.record(admin, "llm-provider:" + id, "PROVIDER_UPDATED", changes(old, p), now);
        return provider(id);
    }

    @Transactional
    public void deleteProvider(UUID admin, UUID id) {
        Provider p = findProvider(id);
        if (config.providerInUse(id)) {
            throw conflict("IN_USE", "Routes use this provider: disable it instead.");
        }
        config.deleteProvider(id);
        events.record(admin, "llm-provider:" + id, "PROVIDER_DELETED", Map.of("code", p.code()), clock.instant());
    }

    private void validateProvider(Provider p, boolean creating) {
        List<ApiException.FieldError> errors = new ArrayList<>();
        if (creating && (p.code() == null || !CODE.matcher(p.code()).matches())) {
            errors.add(err("code", "INVALID", "Lowercase letters, digits and dashes (2 to 64)."));
        }
        if (blank(p.displayName())) {
            errors.add(err("displayName", "REQUIRED", "Required."));
        }
        if (blank(p.legalEntity())) {
            errors.add(err("legalEntity", "REQUIRED", "The company that processes the data."));
        }
        if (p.country() == null || !COUNTRY.matcher(p.country()).matches()) {
            errors.add(err("country", "INVALID", "ISO 3166 alpha-2, e.g. FR."));
        }
        if (p.region() == null) {
            errors.add(err("region", "REQUIRED", "FR, EU, US or OTHER."));
        }
        if (!RequestSanitizer.DIALECTS.contains(p.dialect())) {
            errors.add(err("dialect", "INVALID", "OPENAI or MISTRAL."));
        }
        if (!Set.of("EUR", "USD").contains(p.priceCurrency())) {
            errors.add(err("priceCurrency", "INVALID", "EUR or USD."));
        }
        if (!between(p.timeoutHeadersSeconds(), 1, 600) || !between(p.timeoutFirstByteSeconds(), 1, 900)
                || !between(p.timeoutIdleSeconds(), 1, 900)) {
            errors.add(err("timeouts", "OUT_OF_BOUNDS", "Headers 1–600 s, first byte and idle 1–900 s."));
        }
        if (!errors.isEmpty()) {
            throw ApiException.validation(errors);
        }
        guard.check(p.baseUrl());
    }

    // ================= provider keys

    @Transactional(readOnly = true)
    public List<ProviderKey> keys(UUID providerId) {
        findProvider(providerId);
        return config.keys(providerId);
    }

    @Transactional
    public ProviderKey addKey(UUID admin, UUID providerId, KeyRequest r) {
        findProvider(providerId);
        if (blank(r.label()) || r.label().length() > 64) {
            throw ApiException.validation("label", "INVALID", "1 to 64 characters.");
        }
        String secret = validSecret(r.secret());
        int priority = r.priority() != null ? r.priority() : config.nextKeyPriority(providerId);
        validateKeyNumbers(priority, r.rpmLimit());
        if (config.keyPriorityTaken(providerId, priority, null)) {
            throw conflict("PRIORITY_TAKEN", "Another key of this provider has this rank.");
        }
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        config.insertKey(id, providerId, r.label().strip(), priority, box.seal(secret, id), box.keyId(),
                last4(secret), r.rpmLimit(), now);
        events.record(admin, "llm-provider:" + providerId, "PROVIDER_KEY_ADDED",
                Map.of("key", id.toString(), "label", r.label().strip()), now);
        return config.key(providerId, id).orElseThrow();
    }

    @Transactional
    public ProviderKey updateKey(UUID admin, UUID providerId, UUID keyId, KeyRequest r) {
        Provider p = findProvider(providerId);
        ProviderKey old = config.key(providerId, keyId).orElseThrow(() -> notFound("No such key."));
        String label = or(r.label(), old.label());
        int priority = or(r.priority(), old.priority());
        Integer rpm = r.rpmLimit() != null ? r.rpmLimit() : old.rpmLimit();
        boolean enabled = or(r.enabled(), old.enabled());
        validateKeyNumbers(priority, rpm);
        if (config.keyPriorityTaken(providerId, priority, keyId)) {
            throw conflict("PRIORITY_TAKEN", "Another key of this provider has this rank.");
        }
        if (!enabled && old.enabled() && p.enabled() && config.activeKeyCount(providerId) == 1) {
            throw conflict("LAST_ACTIVE_KEY", "The provider is enabled: keep one active key, or disable it first.");
        }
        Instant now = clock.instant();
        config.updateKey(keyId, label, priority, rpm, enabled);
        Map<String, Object> detail = new LinkedHashMap<>(Map.of("key", keyId.toString(), "enabled", enabled,
                "priority", priority));
        if (r.secret() != null) {
            String secret = validSecret(r.secret());
            config.replaceKeySecret(keyId, box.seal(secret, keyId), box.keyId(), last4(secret), now);
            detail.put("secret", "replaced");
        }
        events.record(admin, "llm-provider:" + providerId, "PROVIDER_KEY_UPDATED", detail, now);
        return config.key(providerId, keyId).orElseThrow();
    }

    @Transactional
    public void deleteKey(UUID admin, UUID providerId, UUID keyId) {
        Provider p = findProvider(providerId);
        ProviderKey k = config.key(providerId, keyId).orElseThrow(() -> notFound("No such key."));
        if (k.enabled() && p.enabled() && config.activeKeyCount(providerId) == 1) {
            throw conflict("LAST_ACTIVE_KEY", "The provider is enabled: keep one active key, or disable it first.");
        }
        config.deleteKey(keyId);
        events.record(admin, "llm-provider:" + providerId, "PROVIDER_KEY_DELETED", Map.of("key", keyId.toString()),
                clock.instant());
    }

    /** Tests every active key (or one) against `GET /models`, and checks the routes' upstream models exist. */
    @Transactional(readOnly = true)
    public List<KeyTest> test(UUID providerId, UUID onlyKey) {
        Provider p = findProvider(providerId);
        guard.check(p.baseUrl());
        Set<String> expected = config.models().stream().filter(m -> m.providerId().equals(providerId))
                .map(Model::upstreamModel).collect(Collectors.toSet());
        List<KeyTest> out = new ArrayList<>();
        for (ProviderKey k : config.keys(providerId)) {
            if ((onlyKey == null && k.enabled()) || k.id().equals(onlyKey)) {
                String secret = box.open(config.keySecret(k.id()), k.id());
                out.add(new KeyTest(k.id(), k.label(), probe.probe(p.baseUrl(), secret, expected)));
            }
        }
        if (onlyKey != null && out.isEmpty()) {
            throw notFound("No such key.");
        }
        return out;
    }

    private String validSecret(String secret) {
        if (secret == null || secret.isBlank() || secret.length() > 512 || secret.strip().contains(" ")) {
            throw ApiException.validation("secret", "INVALID", "The provider's API key (no spaces, up to 512).");
        }
        if (!box.configured()) {
            box.seal("", UUID.randomUUID()); // throws LLM_NOT_CONFIGURED
        }
        return secret.strip();
    }

    private static void validateKeyNumbers(int priority, Integer rpm) {
        if (priority < 1 || (rpm != null && rpm < 1)) {
            throw ApiException.validation("priority", "OUT_OF_BOUNDS", "Rank and limit are positive.");
        }
    }

    static String last4(String secret) {
        return secret.length() <= 4 ? "****" : secret.substring(secret.length() - 4);
    }

    // ================= routes

    @Transactional(readOnly = true)
    public List<ModelView> models() {
        Map<UUID, Provider> providers = config.providers().stream()
                .collect(Collectors.toMap(Provider::id, p -> p));
        return config.models().stream().map(m -> view(m, providers.get(m.providerId()))).toList();
    }

    @Transactional(readOnly = true)
    public ModelView model(UUID id) {
        Model m = findModel(id);
        return view(m, findProvider(m.providerId()));
    }

    @Transactional
    public ModelView createModel(UUID admin, ModelRequest r) {
        int priority = r.priority() != null ? r.priority() : config.nextModelPriority();
        Model m = new Model(null, r.routeId(), r.displayName(), r.description(), r.providerId(), r.upstreamModel(),
                r.recommendedReasoningEffort(), or(r.allowedReasoningEfforts(), List.of()),
                or(r.maxOutputTokens(), 0), or(r.contextWindow(), 0), or(r.extraParams(), Map.of()),
                or(r.costInput(), -1L), or(r.costCachedInput(), -1L), or(r.costOutput(), -1L),
                or(r.marginBp(), 13_000), or(r.minChargeMicroEur(), 0L), or(r.allowedPlans(), List.of()), priority,
                or(r.failoverTarget(), true), or(r.enabled(), false), null, null);
        validateModel(m, true);
        if (config.modelPriorityTaken(priority)) {
            throw conflict("PRIORITY_TAKEN", "Another route has this rank: reorder the routes instead.");
        }
        Instant now = clock.instant();
        UUID id;
        try {
            id = config.insertModel(m, now);
        } catch (DuplicateKeyException e) {
            throw conflict("ALREADY_EXISTS", "Another route has this id.");
        }
        events.record(admin, "llm-route:" + id, "ROUTE_CREATED", Map.of("routeId", m.routeId()), now);
        return model(id);
    }

    @Transactional
    public ModelView updateModel(UUID admin, UUID id, ModelRequest r) {
        Model o = findModel(id);
        List<String> allowed = or(r.allowedReasoningEfforts(), o.allowedReasoningEfforts());
        String recommended = r.recommendedReasoningEffort() != null ? emptyToNull(r.recommendedReasoningEffort())
                : (allowed.isEmpty() ? null : o.recommendedReasoningEffort());
        Model m = new Model(id, o.routeId(), or(r.displayName(), o.displayName()),
                r.description() != null ? r.description() : o.description(), or(r.providerId(), o.providerId()),
                or(r.upstreamModel(), o.upstreamModel()), recommended, allowed,
                or(r.maxOutputTokens(), o.maxOutputTokens()), or(r.contextWindow(), o.contextWindow()),
                or(r.extraParams(), o.extraParams()), or(r.costInput(), o.costInput()),
                or(r.costCachedInput(), o.costCachedInput()), or(r.costOutput(), o.costOutput()),
                or(r.marginBp(), o.marginBp()), or(r.minChargeMicroEur(), o.minChargeMicroEur()),
                or(r.allowedPlans(), o.allowedPlans()), o.priority(), or(r.failoverTarget(), o.failoverTarget()),
                or(r.enabled(), o.enabled()), o.createdAt(), o.updatedAt());
        validateModel(m, false);
        Instant now = clock.instant();
        config.updateModel(m, now);
        events.record(admin, "llm-route:" + id, "ROUTE_UPDATED", changes(o, m), now);
        return model(id);
    }

    @Transactional
    public void deleteModel(UUID admin, UUID id) {
        Model m = findModel(id);
        if (config.modelUsed(id)) {
            throw conflict("IN_USE", "Requests used this route: disable it instead.");
        }
        config.deleteModel(id);
        events.record(admin, "llm-route:" + id, "ROUTE_DELETED", Map.of("routeId", m.routeId()), clock.instant());
    }

    /** Every route, in the new order: rank 1 is the default (deferred uniqueness, one transaction). */
    @Transactional
    public List<ModelView> reorder(UUID admin, List<UUID> order) {
        Set<UUID> existing = config.models().stream().map(Model::id).collect(Collectors.toSet());
        if (order == null || order.size() != existing.size() || !existing.equals(new HashSet<>(order))) {
            throw ApiException.validation("order", "INCOMPLETE", "List every route exactly once.");
        }
        for (int i = 0; i < order.size(); i++) {
            config.setPriority(order.get(i), i + 1);
        }
        events.record(admin, "llm-routes", "ROUTES_REORDERED",
                Map.of("order", order.stream().map(UUID::toString).toList()), clock.instant());
        return models();
    }

    @Transactional
    public List<ModelView> makeDefault(UUID admin, UUID id) {
        findModel(id);
        List<UUID> order = new ArrayList<>(config.models().stream().map(Model::id).toList());
        order.remove(id);
        order.add(0, id);
        return reorder(admin, order);
    }

    @Transactional
    public int setMargin(UUID admin, int marginBp, UUID providerId) {
        if (marginBp < 10_000) {
            throw ApiException.validation("marginBp", "BELOW_COST", "At least 10000 (×1.00): never sell below cost.");
        }
        if (providerId != null) {
            findProvider(providerId);
        }
        Instant now = clock.instant();
        int changed = config.setMargin(marginBp, providerId, now);
        Map<String, Object> detail = new LinkedHashMap<>(Map.of("marginBp", marginBp, "routes", changed));
        if (providerId != null) {
            detail.put("provider", providerId.toString());
        }
        events.record(admin, "llm-routes", "MARGIN_SET", detail, now);
        return changed;
    }

    @Transactional(readOnly = true)
    public PricePreview pricePreview(UUID id) {
        Model m = findModel(id);
        Provider p = findProvider(m.providerId());
        Long fx = config.fxRate(p.priceCurrency(), clock.instant()).orElse(null);
        List<PlanPrice> byPlan = config.plans().stream()
                .map(plan -> new PlanPrice(plan.code(), plan.priceFactorBp(),
                        customer(m, fx, plan.priceFactorBp()), Pricing.sellsAtLoss(m.marginBp(), plan.priceFactorBp())))
                .toList();
        return new PricePreview(m.routeId(), p.priceCurrency(), fx, m.costInput(), m.costCachedInput(), m.costOutput(),
                m.marginBp(), m.minChargeMicroEur(), customer(m, fx, 10_000), byPlan);
    }

    private void validateModel(Model m, boolean creating) {
        List<ApiException.FieldError> errors = new ArrayList<>();
        if (creating && (m.routeId() == null || !ROUTE.matcher(m.routeId()).matches())) {
            errors.add(err("routeId", "INVALID", "Lowercase letters, digits, dots and dashes (2 to 64)."));
        }
        if (blank(m.displayName())) {
            errors.add(err("displayName", "REQUIRED", "Required."));
        }
        if (blank(m.upstreamModel()) || m.upstreamModel().length() > 200) {
            errors.add(err("upstreamModel", "REQUIRED", "The model's name at the provider."));
        }
        if (m.providerId() == null || config.provider(m.providerId()).isEmpty()) {
            errors.add(err("providerId", "UNKNOWN", "No such provider."));
        }
        if (m.maxOutputTokens() < 1 || m.contextWindow() < 1 || m.maxOutputTokens() > m.contextWindow()) {
            errors.add(err("maxOutputTokens", "OUT_OF_BOUNDS", "Positive, and at most the context window."));
        }
        if (m.costInput() < 0 || m.costCachedInput() < 0 || m.costOutput() < 0) {
            errors.add(err("costInput", "REQUIRED", "Purchase prices, micro-units per million tokens, ≥ 0."));
        }
        if (m.marginBp() < 10_000) {
            errors.add(err("marginBp", "BELOW_COST", "At least 10000 (×1.00): never sell below cost."));
        }
        if (m.minChargeMicroEur() < 0) {
            errors.add(err("minChargeMicroEur", "OUT_OF_BOUNDS", "≥ 0."));
        }
        if (!EFFORTS.containsAll(m.allowedReasoningEfforts())) {
            errors.add(err("allowedReasoningEfforts", "INVALID", "Among " + EFFORTS + "."));
        }
        if ((m.recommendedReasoningEffort() == null) != m.allowedReasoningEfforts().isEmpty()
                || (m.recommendedReasoningEffort() != null
                        && !m.allowedReasoningEfforts().contains(m.recommendedReasoningEffort()))) {
            errors.add(err("recommendedReasoningEffort", "INVALID",
                    "One of the allowed values; none when the route has no reasoning."));
        }
        Set<String> reserved = new HashSet<>(m.extraParams().keySet());
        reserved.retainAll(RESERVED_PARAMS);
        if (!reserved.isEmpty()) {
            errors.add(err("extraParams", "RESERVED", "A route cannot force " + reserved + "."));
        }
        if (!errors.isEmpty()) {
            throw ApiException.validation(errors);
        }
    }

    private ModelView view(Model m, Provider p) {
        Long fx = p == null ? null : config.fxRate(p.priceCurrency(), clock.instant()).orElse(null);
        return new ModelView(m, p == null ? null : p.code(), p == null ? null : p.priceCurrency(), fx,
                customer(m, fx, 10_000));
    }

    private static Map<String, BigDecimal> customer(Model m, Long fx, int factor) {
        if (fx == null) {
            return Map.of();
        }
        Map<String, BigDecimal> prices = new LinkedHashMap<>();
        prices.put("input", Pricing.customerEurPerMtok(m.costInput(), fx, m.marginBp(), factor));
        prices.put("cached_input", Pricing.customerEurPerMtok(m.costCachedInput(), fx, m.marginBp(), factor));
        prices.put("output", Pricing.customerEurPerMtok(m.costOutput(), fx, m.marginBp(), factor));
        return prices;
    }

    // ================= plans and exchange rates

    @Transactional(readOnly = true)
    public List<Plan> plans() {
        return config.plans();
    }

    @Transactional(readOnly = true)
    public Plan plan(UUID id) {
        return config.plan(id).orElseThrow(() -> notFound("No such plan."));
    }

    @Transactional
    public Plan createPlan(UUID admin, PlanRequest r) {
        Plan p = new Plan(null, r.code(), r.displayName(), or(r.monthlyBudgetMicroEur(), -1L),
                or(r.priceFactorBp(), 10_000), or(r.requestsPerMinute(), 20), or(r.concurrentStreams(), 2),
                or(r.maxRequestBytes(), 1_048_576), or(r.euOnly(), true), or(r.alertThresholds(), List.of(80, 100)),
                null, null);
        validatePlan(p, true);
        Instant now = clock.instant();
        UUID id;
        try {
            id = config.insertPlan(p, now);
        } catch (DuplicateKeyException e) {
            throw conflict("ALREADY_EXISTS", "A plan already has this code.");
        }
        events.record(admin, "llm-plan:" + id, "PLAN_CREATED", Map.of("code", p.code()), now);
        return plan(id);
    }

    @Transactional
    public Plan updatePlan(UUID admin, UUID id, PlanRequest r) {
        Plan o = plan(id);
        Plan p = new Plan(id, o.code(), or(r.displayName(), o.displayName()),
                or(r.monthlyBudgetMicroEur(), o.monthlyBudgetMicroEur()), or(r.priceFactorBp(), o.priceFactorBp()),
                or(r.requestsPerMinute(), o.requestsPerMinute()), or(r.concurrentStreams(), o.concurrentStreams()),
                or(r.maxRequestBytes(), o.maxRequestBytes()), or(r.euOnly(), o.euOnly()),
                or(r.alertThresholds(), o.alertThresholds()), o.createdAt(), o.updatedAt());
        validatePlan(p, false);
        Instant now = clock.instant();
        config.updatePlan(p, now);
        events.record(admin, "llm-plan:" + id, "PLAN_UPDATED", changes(o, p), now);
        return plan(id);
    }

    @Transactional
    public void deletePlan(UUID admin, UUID id) {
        Plan p = plan(id);
        config.deletePlan(id);
        events.record(admin, "llm-plan:" + id, "PLAN_DELETED", Map.of("code", p.code()), clock.instant());
    }

    private void validatePlan(Plan p, boolean creating) {
        List<ApiException.FieldError> errors = new ArrayList<>();
        if (creating && (p.code() == null || !CODE.matcher(p.code()).matches())) {
            errors.add(err("code", "INVALID", "Lowercase letters, digits and dashes (2 to 64)."));
        }
        if (blank(p.displayName())) {
            errors.add(err("displayName", "REQUIRED", "Required."));
        }
        if (p.monthlyBudgetMicroEur() < 0) {
            errors.add(err("monthlyBudgetMicroEur", "REQUIRED", "Credits included per period, micro-euros, ≥ 0."));
        }
        if (!between(p.priceFactorBp(), 5_000, 20_000)) {
            errors.add(err("priceFactorBp", "OUT_OF_BOUNDS", "Between 5000 and 20000."));
        }
        if (p.requestsPerMinute() < 1 || p.concurrentStreams() < 1 || p.maxRequestBytes() < 1) {
            errors.add(err("requestsPerMinute", "OUT_OF_BOUNDS", "Positive limits."));
        }
        if (!Set.of(50, 75, 80, 90, 95, 100).containsAll(p.alertThresholds()) || !p.alertThresholds().contains(100)) {
            errors.add(err("alertThresholds", "INVALID", "Among 50, 75, 80, 90, 95, 100; 100 included."));
        }
        boolean loss = config.models().stream().anyMatch(m -> Pricing.sellsAtLoss(m.marginBp(), p.priceFactorBp()));
        if (loss) {
            errors.add(err("priceFactorBp", "BELOW_COST", "With this factor a route would sell below cost."));
        }
        if (!errors.isEmpty()) {
            throw ApiException.validation(errors);
        }
    }

    @Transactional(readOnly = true)
    public List<FxRate> fxRates() {
        return config.fxRates();
    }

    @Transactional
    public List<FxRate> addFxRate(UUID admin, FxRequest r) {
        if (!"USD".equals(r.currency()) || r.eurPerUnitMicro() == null || r.eurPerUnitMicro() < 1) {
            throw ApiException.validation("eurPerUnitMicro", "INVALID", "USD and a positive rate (micro-EUR per unit).");
        }
        Instant now = clock.instant();
        Instant from = or(r.validFrom(), now);
        try {
            config.insertFxRate(r.currency(), from, r.eurPerUnitMicro(), admin, now);
        } catch (DuplicateKeyException e) {
            throw conflict("ALREADY_EXISTS", "A rate already starts at this instant.");
        }
        events.record(admin, "llm-fx:" + r.currency(), "FX_RATE_ADDED",
                Map.of("validFrom", from.toString(), "eurPerUnitMicro", r.eurPerUnitMicro()), now);
        return fxRates();
    }

    // ================= helpers

    private Provider findProvider(UUID id) {
        return config.provider(id).orElseThrow(() -> notFound("No such provider."));
    }

    private Model findModel(UUID id) {
        return config.model(id).orElseThrow(() -> notFound("No such route."));
    }

    /** The fields that differ between two versions of a record (audit trail; never a secret). (pure, tested) */
    static Map<String, Object> changes(Record before, Record after) {
        Map<String, Object> out = new LinkedHashMap<>();
        var components = before.getClass().getRecordComponents();
        for (var c : components) {
            if (c.getName().equals("updatedAt") || c.getName().equals("createdAt")) {
                continue;
            }
            try {
                Object a = c.getAccessor().invoke(before);
                Object b = c.getAccessor().invoke(after);
                if (!Objects.equals(a, b)) {
                    out.put(c.getName(), String.valueOf(b));
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }

    private static <T> T or(T value, T fallback) {
        return value != null ? value : fallback;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static boolean between(int v, int min, int max) {
        return v >= min && v <= max;
    }

    private static ApiException.FieldError err(String field, String code, String message) {
        return new ApiException.FieldError(field, code, message);
    }

    private static ApiException conflict(String code, String detail) {
        return new ApiException(HttpStatus.CONFLICT, code, detail);
    }

    private static ApiException notFound(String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", detail);
    }
}
