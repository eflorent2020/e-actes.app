package fr.alex_app.api.llm.admin;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.llm.admin.LlmAdminService.FxRequest;
import fr.alex_app.api.llm.admin.LlmAdminService.KeyRequest;
import fr.alex_app.api.llm.admin.LlmAdminService.KeyTest;
import fr.alex_app.api.llm.admin.LlmAdminService.ModelRequest;
import fr.alex_app.api.llm.admin.LlmAdminService.ModelView;
import fr.alex_app.api.llm.admin.LlmAdminService.PlanRequest;
import fr.alex_app.api.llm.admin.LlmAdminService.PricePreview;
import fr.alex_app.api.llm.admin.LlmAdminService.ProviderRequest;
import fr.alex_app.api.llm.admin.LlmAdminService.ProviderView;
import fr.alex_app.api.llm.config.LlmConfig.FxRate;
import fr.alex_app.api.llm.config.LlmConfig.Plan;
import fr.alex_app.api.llm.config.LlmConfig.ProviderKey;
import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.otp.SensitiveAdminAction;

/** The router's configuration (openapi.yaml tag "Model router — admin", CONCEPTION-model-router.md §5.4). */
@RestController
@RequestMapping("/admin/llm")
class LlmConfigAdminController {

    record OrderRequest(List<UUID> order) {
    }

    record MarginRequest(Integer marginBp, UUID providerId) {
    }

    record MarginResult(int routes) {
    }

    private final LlmAdminService admin;

    LlmConfigAdminController(LlmAdminService admin) {
        this.admin = admin;
    }

    // --- providers

    @GetMapping("/providers")
    List<ProviderView> providers() {
        return admin.providers();
    }

    @PostMapping("/providers")
    @ResponseStatus(HttpStatus.CREATED)
    ProviderView createProvider(@AuthenticationPrincipal AuthUser user, @RequestBody ProviderRequest body) {
        return admin.createProvider(user.id(), body);
    }

    @GetMapping("/providers/{providerId}")
    ProviderView provider(@PathVariable UUID providerId) {
        return admin.provider(providerId);
    }

    @PatchMapping("/providers/{providerId}")
    ProviderView updateProvider(@AuthenticationPrincipal AuthUser user, @PathVariable UUID providerId,
            @RequestBody ProviderRequest body) {
        return admin.updateProvider(user.id(), providerId, body);
    }

    @DeleteMapping("/providers/{providerId}")
    ResponseEntity<Void> deleteProvider(@AuthenticationPrincipal AuthUser user, @PathVariable UUID providerId) {
        admin.deleteProvider(user.id(), providerId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/providers/{providerId}/test")
    List<KeyTest> testProvider(@PathVariable UUID providerId) {
        return admin.test(providerId, null);
    }

    // --- provider keys

    @GetMapping("/providers/{providerId}/keys")
    List<ProviderKey> keys(@PathVariable UUID providerId) {
        return admin.keys(providerId);
    }

    @PostMapping("/providers/{providerId}/keys")
    @ResponseStatus(HttpStatus.CREATED)
    @SensitiveAdminAction("add an API key of a model provider")
    ProviderKey addKey(@AuthenticationPrincipal AuthUser user, @PathVariable UUID providerId,
            @RequestBody KeyRequest body) {
        return admin.addKey(user.id(), providerId, body);
    }

    @PatchMapping("/providers/{providerId}/keys/{keyId}")
    @SensitiveAdminAction("change an API key of a model provider")
    ProviderKey updateKey(@AuthenticationPrincipal AuthUser user, @PathVariable UUID providerId,
            @PathVariable UUID keyId, @RequestBody KeyRequest body) {
        return admin.updateKey(user.id(), providerId, keyId, body);
    }

    @DeleteMapping("/providers/{providerId}/keys/{keyId}")
    @SensitiveAdminAction("remove an API key of a model provider")
    ResponseEntity<Void> deleteKey(@AuthenticationPrincipal AuthUser user, @PathVariable UUID providerId,
            @PathVariable UUID keyId) {
        admin.deleteKey(user.id(), providerId, keyId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/providers/{providerId}/keys/{keyId}/test")
    KeyTest testKey(@PathVariable UUID providerId, @PathVariable UUID keyId) {
        return admin.test(providerId, keyId).get(0);
    }

    // --- routes

    @GetMapping("/models")
    List<ModelView> models() {
        return admin.models();
    }

    @PostMapping("/models")
    @ResponseStatus(HttpStatus.CREATED)
    ModelView createModel(@AuthenticationPrincipal AuthUser user, @RequestBody ModelRequest body) {
        return admin.createModel(user.id(), body);
    }

    @GetMapping("/models/{modelId}")
    ModelView model(@PathVariable UUID modelId) {
        return admin.model(modelId);
    }

    @PatchMapping("/models/{modelId}")
    ModelView updateModel(@AuthenticationPrincipal AuthUser user, @PathVariable UUID modelId,
            @RequestBody ModelRequest body) {
        return admin.updateModel(user.id(), modelId, body);
    }

    @DeleteMapping("/models/{modelId}")
    ResponseEntity<Void> deleteModel(@AuthenticationPrincipal AuthUser user, @PathVariable UUID modelId) {
        admin.deleteModel(user.id(), modelId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/models/priorities")
    List<ModelView> reorder(@AuthenticationPrincipal AuthUser user, @RequestBody OrderRequest body) {
        return admin.reorder(user.id(), body.order());
    }

    @PutMapping("/models/{modelId}/default")
    List<ModelView> makeDefault(@AuthenticationPrincipal AuthUser user, @PathVariable UUID modelId) {
        return admin.makeDefault(user.id(), modelId);
    }

    @PatchMapping("/models/margin")
    @SensitiveAdminAction("change the margin of several routes")
    MarginResult margin(@AuthenticationPrincipal AuthUser user, @RequestBody MarginRequest body) {
        return new MarginResult(admin.setMargin(user.id(), body.marginBp() == null ? 0 : body.marginBp(),
                body.providerId()));
    }

    @GetMapping("/models/{modelId}/price-preview")
    PricePreview pricePreview(@PathVariable UUID modelId) {
        return admin.pricePreview(modelId);
    }

    // --- plans and exchange rates

    @GetMapping("/plans")
    List<Plan> plans() {
        return admin.plans();
    }

    @PostMapping("/plans")
    @ResponseStatus(HttpStatus.CREATED)
    Plan createPlan(@AuthenticationPrincipal AuthUser user, @RequestBody PlanRequest body) {
        return admin.createPlan(user.id(), body);
    }

    @GetMapping("/plans/{planId}")
    Plan plan(@PathVariable UUID planId) {
        return admin.plan(planId);
    }

    @PatchMapping("/plans/{planId}")
    Plan updatePlan(@AuthenticationPrincipal AuthUser user, @PathVariable UUID planId, @RequestBody PlanRequest body) {
        return admin.updatePlan(user.id(), planId, body);
    }

    @DeleteMapping("/plans/{planId}")
    ResponseEntity<Void> deletePlan(@AuthenticationPrincipal AuthUser user, @PathVariable UUID planId) {
        admin.deletePlan(user.id(), planId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/fx-rates")
    List<FxRate> fxRates() {
        return admin.fxRates();
    }

    @PostMapping("/fx-rates")
    @ResponseStatus(HttpStatus.CREATED)
    List<FxRate> addFxRate(@AuthenticationPrincipal AuthUser user, @RequestBody FxRequest body) {
        return admin.addFxRate(user.id(), body);
    }

}
