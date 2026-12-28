package fr.alex_app.api.billing.entitlement;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.otp.SensitiveAdminAction;

/** Rights of an account (§F4): its own, and an admin's view with grants by hand. */
@RestController
class EntitlementController {

    record GrantRequest(String productCode, Instant validUntil, String reason) {
    }

    private final EntitlementService entitlements;

    EntitlementController(EntitlementService entitlements) {
        this.entitlements = entitlements;
    }

    @GetMapping("/account/billing/entitlements")
    List<Entitlement> mine(@AuthenticationPrincipal AuthUser user) {
        return entitlements.forUser(user.id());
    }

    @GetMapping("/admin/users/{userId}/entitlements")
    List<Entitlement> of(@PathVariable UUID userId) {
        return entitlements.forUser(userId);
    }

    @PostMapping("/admin/users/{userId}/entitlements")
    @ResponseStatus(HttpStatus.CREATED)
    @SensitiveAdminAction("grant a product by hand")
    List<Entitlement> grant(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId,
            @RequestBody GrantRequest body) {
        return entitlements.grantByAdmin(admin.id(), userId, body.productCode(), body.validUntil(), body.reason());
    }

    @DeleteMapping("/admin/users/{userId}/entitlements/{entitlementId}")
    @SensitiveAdminAction("end a right granted by hand")
    ResponseEntity<Void> end(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId,
            @PathVariable UUID entitlementId) {
        entitlements.endByAdmin(admin.id(), userId, entitlementId);
        return ResponseEntity.noContent().build();
    }
}
