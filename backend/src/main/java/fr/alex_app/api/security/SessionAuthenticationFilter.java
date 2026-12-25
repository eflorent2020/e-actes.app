package fr.alex_app.api.security;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import fr.alex_app.api.account.SessionRepository;
import fr.alex_app.api.config.EactesProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Turns a valid session cookie into the request's authentication (roles become ROLE_* authorities). An unknown or
 * expired cookie is simply ignored: the request stays anonymous and protected endpoints answer 401.
 */
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private final SessionRepository sessions;
    private final SessionCookies cookies;
    private final EactesProperties.Session config;
    private final Clock clock;

    public SessionAuthenticationFilter(SessionRepository sessions, SessionCookies cookies, EactesProperties properties,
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
            sessions.find(token, now).ifPresent(session -> {
                sessions.touch(session.id(), config.ttl(), now);
                AuthUser user = new AuthUser(session.userId(), session.email(), session.roles(), session.id());
                var authorities = session.roles().stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
                SecurityContextHolder.getContext()
                        .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, authorities));
            });
        }
        chain.doFilter(request, response);
    }
}
