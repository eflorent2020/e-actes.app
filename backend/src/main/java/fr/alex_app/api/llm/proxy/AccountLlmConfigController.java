package fr.alex_app.api.llm.proxy;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.llm.LlmProperties;
import fr.alex_app.api.llm.policy.Policy;
import fr.alex_app.api.llm.policy.PolicyResolver;
import fr.alex_app.api.llm.routing.RoutePlanner;
import fr.alex_app.api.llm.routing.RoutePlanner.Candidate;
import fr.alex_app.api.security.AuthUser;

/**
 * What the lawyer copies into Copilot (SPEC-10-espace-client.md §4.5, besoin B9 de SPEC-00-socle.md): the base URL,
 * the model to choose and the routes the account may use, for the site's session — the same content as
 * GET /desktop/llm/v1/config and GET /llm/v1/models, without an API key.
 */
@RestController
class AccountLlmConfigController {

    /** One route, as the account sees it: never a purchase price, a margin or a provider's identifier. */
    record ConfigModel(String id, String displayName, String description, String provider, String region,
            String regionLabel, boolean isDefault, Integer contextWindow, Map<String, BigDecimal> priceEurPerMtok) {
    }

    /**
     * `defaultModel` is `auto` (the router picks the account's default route, which can change without touching
     * Copilot); `recommendedModel` is that route today. `access` is false without the AI offer (role LLM_ROUTER):
     * the site then shows the bring-your-own-key mode.
     */
    record ClientConfig(String baseUrl, String defaultModel, String recommendedModel, boolean access,
            List<ConfigModel> models) {
    }

    private final PolicyResolver policies;
    private final RoutePlanner planner;
    private final ModelDescriber describer;
    private final LlmProperties llm;
    private final AlexProperties properties;

    AccountLlmConfigController(PolicyResolver policies, RoutePlanner planner, ModelDescriber describer,
            LlmProperties llm, AlexProperties properties) {
        this.policies = policies;
        this.planner = planner;
        this.describer = describer;
        this.llm = llm;
        this.properties = properties;
    }

    @GetMapping("/account/llm/config")
    ClientConfig config(@AuthenticationPrincipal AuthUser user) {
        String base = URI.create(properties.oauth().issuer().replaceAll("/+$", "") + "/llm/v1").toString();
        Optional<Policy> policy = llm.enabled() ? policies.resolve(user.id()).filter(p -> !p.suspended())
                : Optional.empty();
        if (policy.isEmpty()) {
            return new ClientConfig(base, "auto", null, false, List.of());
        }
        List<Candidate> visible = planner.visible(planner.catalog(), policy.get(), null);
        List<ConfigModel> models = new ArrayList<>();
        for (int i = 0; i < visible.size(); i++) {
            models.add(view(describer.describe(visible.get(i), i == 0, policy.get())));
        }
        return new ClientConfig(base, "auto", models.isEmpty() ? null : models.get(0).id(), true, models);
    }

    @SuppressWarnings("unchecked")
    private static ConfigModel view(Map<String, Object> m) {
        return new ConfigModel((String) m.get("id"), (String) m.get("alex_display_name"),
                (String) m.get("alex_description"), (String) m.get("alex_provider"), (String) m.get("alex_region"),
                (String) m.get("alex_region_label"), Boolean.TRUE.equals(m.get("alex_default")),
                (Integer) m.get("alex_context_window"), (Map<String, BigDecimal>) m.get("alex_price_eur_per_mtok"));
    }
}
