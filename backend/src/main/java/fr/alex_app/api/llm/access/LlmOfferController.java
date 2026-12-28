package fr.alex_app.api.llm.access;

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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.otp.SensitiveAdminAction;

/** The AI given away by an admin (§9.6). */
@RestController
class LlmOfferController {

    private final LlmOfferService offers;

    LlmOfferController(LlmOfferService offers) {
        this.offers = offers;
    }

    @GetMapping("/admin/llm/offers")
    List<LlmOfferService.Offer> list() {
        return offers.offers();
    }

    @PostMapping("/admin/users/{userId}/llm-offer")
    @ResponseStatus(HttpStatus.CREATED)
    @SensitiveAdminAction("offer the AI assistant")
    LlmOfferService.Offer grant(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId,
            @RequestBody LlmOfferService.OfferRequest body) {
        return offers.grant(admin.id(), userId, body);
    }

    @PatchMapping("/admin/users/{userId}/llm-offer")
    @SensitiveAdminAction("change an offered AI assistant")
    LlmOfferService.Offer change(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId,
            @RequestBody LlmOfferService.OfferRequest body) {
        return offers.change(admin.id(), userId, body);
    }

    @DeleteMapping("/admin/users/{userId}/llm-offer")
    @SensitiveAdminAction("end an offered AI assistant")
    ResponseEntity<Void> end(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId) {
        offers.end(admin.id(), userId);
        return ResponseEntity.noContent().build();
    }
}
