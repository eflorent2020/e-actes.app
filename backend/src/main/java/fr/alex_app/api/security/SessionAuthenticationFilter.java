package fr.alex_app.api.security;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import fr.alex_app.api.account.SessionRepository;
import fr.alex_app.api.config.AlexProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Turns a valid session cookie into the request's authentication (roles become ROLE_* authorities). An unknown or
 * expired cookie is simply ignored: the request stays anonymous and protected endpoints answer 401.
 *
 * An administrator whose session has not passed the second factor yet (CONCEPTION-admin-otp.md §A2) only reaches
 * the second-factor routes, the logout, the CSRF cookie and `GET /account`; anything else answers 401 MFA_REQUIRED.
 */
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private final SessionRepository sessions;
    private final SessionCookies cookies;
    private final AlexProperties.Session config;
    private final Clock clock;

    public SessionAuthenticationFilter(SessionRepository sessions, SessionCookies cookies, AlexProperties properties,
            Clock clock) {
        this.sessions = sessions;
        this.cookies = cookies;
        this.config = properties.session();
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = cookies.read(request);
        if (token != null) {
            Instant now = clock.instant();
            var found = sessions.find(token, now);
            if (found.isPresent()) {
                var session = found.get();
                sessions.touch(session.id(), config.ttl(), now);
                AuthUser user = new AuthUser(session.userId(), session.email(), session.roles(), session.id(),
                        session.mfaVerifiedAt(), session.mfaStepUpAt(), session.otpActive());
                var authorities = session.roles().stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
                SecurityContextHolder.getContext()
                        .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, authorities));
                if (user.mfaPending() && !allowedWhilePending(request)) {
                    SecurityConfig.problem(response, 401, "MFA_REQUIRED",
                            "Enter the code of your authenticator app first.");
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }

    /** What a session waiting for the second factor may do. (pure, tested) */
    static boolean allowedWhilePending(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith("/auth/otp/") || path.equals("/auth/logout") || path.equals("/auth/csrf")
                || (path.equals("/account") && "GET".equals(request.getMethod()));
    }
}
