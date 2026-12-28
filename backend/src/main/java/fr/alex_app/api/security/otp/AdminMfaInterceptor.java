package fr.alex_app.api.security.otp;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.config.AdminMfaProperties;
import fr.alex_app.api.mail.Outbox.Template;
import fr.alex_app.api.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Every /admin/** handler (CONCEPTION-admin-otp.md §A2, §A5): the administrator has a second factor, the session
 * passed it less than `max-age` ago, and a @SensitiveAdminAction also needs a step-up less than `step-up-ttl` ago.
 * A sensitive action that succeeded is recorded and announced to every administrator.
 */
@Component
public class AdminMfaInterceptor implements HandlerInterceptor {

    private final AdminMfaProperties config;
    private final AdminEvents events;
    private final Clock clock;

    public AdminMfaInterceptor(AdminMfaProperties config, AdminEvents events, Clock clock) {
        this.config = config;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!config.required() || !(handler instanceof HandlerMethod method)) {
            return true;
        }
        AuthUser user = currentUser();
        if (user == null) {
            return true; // Spring Security already answered 401 / 403
        }
        Instant now = clock.instant();
        if (!user.otpActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MFA_ENROLLMENT_REQUIRED",
                    "Set up your authenticator app before using the administration.");
        }
        if (user.mfaVerifiedAt() == null || !user.mfaVerifiedAt().plus(config.maxAge()).isAfter(now)) {
            throw OtpService.mfaRequired();
        }
        if (method.hasMethodAnnotation(SensitiveAdminAction.class)
                && (user.mfaStepUpAt() == null || !user.mfaStepUpAt().plus(config.stepUpTtl()).isAfter(now))) {
            throw OtpService.stepUpRequired();
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
            Exception ex) {
        if (!(handler instanceof HandlerMethod method) || ex != null || response.getStatus() >= 300) {
            return;
        }
        SensitiveAdminAction sensitive = method.getMethodAnnotation(SensitiveAdminAction.class);
        AuthUser user = currentUser();
        if (sensitive == null || user == null) {
            return;
        }
        Instant now = clock.instant();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        events.record(user.id(), path, request.getMethod() + " " + sensitive.value(), Map.of(), now);
        events.emailAdmins(Template.ADMIN_SENSITIVE_ACTION,
                Map.of("actor", user.email(), "action", sensitive.value()), now);
    }

    private static AuthUser currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthUser u ? u : null;
    }
}
