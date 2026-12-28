package fr.alex_app.api.security.otp;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Another administrator's second factor (CONCEPTION-admin-otp.md §A3). */
@RestController
@RequestMapping("/admin/users/{userId}/otp")
class OtpAdminController {

    record ResetRequest(@NotBlank @Size(max = 500) String reason) {
    }

    private final OtpService otp;

    OtpAdminController(OtpService otp) {
        this.otp = otp;
    }

    @GetMapping
    OtpService.AdminView view(@PathVariable UUID userId) {
        return otp.adminView(userId);
    }

    @DeleteMapping
    @SensitiveAdminAction("reset the second factor of an administrator")
    ResponseEntity<Void> reset(@AuthenticationPrincipal AuthUser actor, @PathVariable UUID userId,
            @Valid @RequestBody ResetRequest body) {
        otp.reset(actor, userId, body.reason());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/unlock")
    @SensitiveAdminAction("unlock the second factor of an administrator")
    ResponseEntity<Void> unlock(@AuthenticationPrincipal AuthUser actor, @PathVariable UUID userId) {
        otp.unlock(actor, userId);
        return ResponseEntity.noContent().build();
    }
}
