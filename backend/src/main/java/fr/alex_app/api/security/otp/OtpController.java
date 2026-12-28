package fr.alex_app.api.security.otp;

import java.time.Instant;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.SessionCookies;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The administrator's own second factor (openapi.yaml tag "Admin security", CONCEPTION-admin-otp.md §A6). */
@RestController
@RequestMapping("/auth/otp")
class OtpController {

    record CodeRequest(@Size(max = 6) String code, @Size(max = 32) String recoveryCode) {
    }

    record EnrollRequest(@NotBlank @Size(max = 256) String password) {
    }

    record ConfirmRequest(@NotBlank @Size(max = 6) String code) {
    }

    record StepUp(Instant validUntil) {
    }

    record RecoveryCodes(List<String> recoveryCodes) {
    }

    private final OtpService otp;
    private final SessionCookies cookies;

    OtpController(OtpService otp, SessionCookies cookies) {
        this.otp = otp;
        this.cookies = cookies;
    }

    @GetMapping("/status")
    OtpService.Status status(@AuthenticationPrincipal AuthUser user) {
        return otp.status(user);
    }

    @PostMapping("/verify")
    ResponseEntity<Void> verify(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody CodeRequest body,
            HttpServletResponse response) {
        cookies.set(response, otp.verify(user, body.code(), body.recoveryCode()));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/step-up")
    StepUp stepUp(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody CodeRequest body) {
        return new StepUp(otp.stepUp(user, body.code(), body.recoveryCode()));
    }

    @PostMapping("/enroll")
    OtpService.Enrollment enroll(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody EnrollRequest body) {
        return otp.enroll(user, body.password());
    }

    @PostMapping("/enroll/confirm")
    RecoveryCodes confirm(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody ConfirmRequest body,
            HttpServletResponse response) {
        OtpService.Confirmed confirmed = otp.confirm(user, body.code());
        cookies.set(response, confirmed.sessionToken());
        return new RecoveryCodes(confirmed.recoveryCodes());
    }

    @DeleteMapping("/enroll")
    ResponseEntity<Void> cancel(@AuthenticationPrincipal AuthUser user) {
        otp.cancelEnrollment(user);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/recovery-codes")
    RecoveryCodes regenerate(@AuthenticationPrincipal AuthUser user) {
        return new RecoveryCodes(otp.regenerateRecoveryCodes(user));
    }
}
