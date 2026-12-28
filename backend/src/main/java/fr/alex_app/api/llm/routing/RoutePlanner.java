package fr.alex_app.api.llm.routing;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.llm.LlmSettings;
import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;
import fr.alex_app.api.llm.config.LlmConfig.Model;
import fr.alex_app.api.llm.config.LlmConfig.Provider;
import fr.alex_app.api.llm.config.LlmConfigRepository;
import fr.alex_app.api.llm.policy.Policy;

/**
 * Which routes a request may use, in which order (CONCEPTION-model-router.md §5.5): the requested route (or the
 * first one the account may use, for `auto`), then the next ranks that accept a failover, are open to the plan, in
 * the allowed region and large enough; routes in quarantine go last; at most `max-attempts`.
 */
@Component
public class RoutePlanner {

    public enum Reason {
        DISABLED, NO_KEY, PLAN, REGION, KEY, CONTEXT, NOT_FAILOVER_TARGET, QUARANTINED
    }

    public record Candidate(Model model, Provider provider) {
    }

    public record Excluded(String routeId, Reason reason) {
    }

    public record Plan(String requested, List<Candidate> candidates, List<Excluded> excluded) {
    }

    /** Everything the plan depends on, read once per request. */
    public record Catalog(List<Model> models, Map<UUID, Provider> providers, Map<UUID, Integer> activeKeys) {
    }

    private final LlmConfigRepository config;
    private final RouteHealth health;
    private final AppSettings settings;
    private final fr.alex_app.api.llm.metering.LlmAlerts alerts;

    public RoutePlanner(LlmConfigRepository config, RouteHealth health, AppSettings settings,
            fr.alex_app.api.llm.metering.LlmAlerts alerts) {
        this.config = config;
        this.health = health;
        this.settings = settings;
        this.alerts = alerts;
    }

    public Catalog catalog() {
        List<Provider> providers = config.providers();
        Map<UUID, Integer> keys = providers.stream().collect(Collectors.toMap(Provider::id, p -> config.activeKeyCount(p.id())));
        return new Catalog(config.models(), providers.stream().collect(Collectors.toMap(Provider::id, Function.identity())),
                keys);
    }

    /** Why a route is not open to this policy and key (empty: it is). (pure, tested) */
    public static Optional<Reason> exclusion(Catalog c, Model m, Policy p, List<String> keyRoutes, long inputTokens) {
        Provider provider = c.providers().get(m.providerId());
        if (!m.enabled() || provider == null || !provider.enabled()) {
            return Optional.of(Reason.DISABLED);
        }
        if (c.activeKeys().getOrDefault(provider.id(), 0) == 0) {
            return Optional.of(Reason.NO_KEY);
        }
        if (!m.allowedPlans().isEmpty() && !m.allowedPlans().contains(p.planCode())) {
            return Optional.of(Reason.PLAN);
        }
        if (p.euOnly() && !provider.region().inEu()) {
            return Optional.of(Reason.REGION);
        }
        if (keyRoutes != null && !keyRoutes.contains(m.routeId())) {
            return Optional.of(Reason.KEY);
        }
        if (inputTokens > m.contextWindow()) {
            return Optional.of(Reason.CONTEXT);
        }
        return Optional.empty();
    }

    /** The routes the account may see (/models), by rank. */
    public List<Candidate> visible(Catalog c, Policy p, List<String> keyRoutes) {
        return c.models().stream().filter(m -> exclusion(c, m, p, keyRoutes, 0).isEmpty())
                .map(m -> new Candidate(m, c.providers().get(m.providerId()))).toList();
    }

    public Plan plan(Policy p, String requested, List<String> keyRoutes, long inputTokens, boolean failover) {
        Catalog c = catalog();
        List<Excluded> excluded = new ArrayList<>();
        Model head;
        boolean auto = requested == null || requested.isBlank() || "auto".equals(requested);
        if (auto) {
            head = c.models().stream().filter(m -> exclusion(c, m, p, keyRoutes, inputTokens).isEmpty())
                    .min((a, b) -> Integer.compare(rank(a), rank(b))).orElse(null);
            if (head == null) {
                c.models().forEach(m -> exclusion(c, m, p, keyRoutes, inputTokens)
                        .ifPresent(r -> excluded.add(new Excluded(m.routeId(), r))));
                alerts.noRoute();
                throw new OpenAiException(HttpStatus.SERVICE_UNAVAILABLE, "no_route_available", "server_error",
                        "No model is available for this account right now.", false, null);
            }
        } else {
            head = c.models().stream().filter(m -> m.routeId().equals(requested)).findFirst()
                    .orElseThrow(() -> notFound(requested));
            Optional<Reason> why = exclusion(c, head, p, keyRoutes, inputTokens);
            if (why.isPresent()) {
                throw switch (why.get()) {
                    case DISABLED, NO_KEY -> notFound(requested);
                    case REGION -> new OpenAiException(HttpStatus.FORBIDDEN, "region_not_allowed", "invalid_request_error",
                            "This model runs outside the EU, which your plan does not allow.", false, null);
                    case CONTEXT -> new OpenAiException(HttpStatus.BAD_REQUEST, "context_length_exceeded",
                            "invalid_request_error", "The request is larger than this model's context window.", false, null);
                    default -> new OpenAiException(HttpStatus.FORBIDDEN, "model_not_allowed", "invalid_request_error",
                            "Your plan does not include this model.", false, null);
                };
            }
        }
        List<Candidate> healthy = new ArrayList<>();
        List<Candidate> quarantined = new ArrayList<>();
        add(head, c, healthy, quarantined);
        if (failover) {
            for (Model m : c.models()) {
                if (m.id().equals(head.id()) || rank(m) <= rank(head)) {
                    continue;
                }
                Optional<Reason> why = exclusion(c, m, p, keyRoutes, inputTokens);
                if (why.isPresent()) {
                    excluded.add(new Excluded(m.routeId(), why.get()));
                } else if (!m.failoverTarget()) {
                    excluded.add(new Excluded(m.routeId(), Reason.NOT_FAILOVER_TARGET));
                } else {
                    add(m, c, healthy, quarantined);
                }
            }
        }
        List<Candidate> all = new ArrayList<>(healthy);
        all.addAll(quarantined);
        quarantined.forEach(q -> excluded.add(new Excluded(q.model().routeId(), Reason.QUARANTINED)));
        int max = (int) settings.number(LlmSettings.FAILOVER_MAX_ATTEMPTS);
        return new Plan(auto ? "auto" : requested, all.subList(0, Math.min(max, all.size())), excluded);
    }

    private void add(Model m, Catalog c, List<Candidate> healthy, List<Candidate> quarantined) {
        Candidate candidate = new Candidate(m, c.providers().get(m.providerId()));
        (health.quarantined(RouteHealth.route(m.id())) ? quarantined : healthy).add(candidate);
    }

    private static int rank(Model m) {
        return m.priority();
    }

    private static OpenAiException notFound(String route) {
        return new OpenAiException(HttpStatus.NOT_FOUND, "model_not_found", "invalid_request_error",
                "The model `" + route + "` does not exist or is not available.", false, null);
    }
}
