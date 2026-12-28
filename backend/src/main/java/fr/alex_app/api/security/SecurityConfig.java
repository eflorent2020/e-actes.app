package fr.alex_app.api.security;

import java.io.IOException;
import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

import fr.alex_app.api.account.SessionRepository;
import fr.alex_app.api.config.AlexProperties;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Website authentication: the session cookie (SessionAuthenticationFilter), no HTTP session, no form login.
 *
 * CSRF: Spring's cookie repository. The `XSRF-TOKEN` cookie (readable by the site's scripts, Path=/) must be echoed
 * in `X-XSRF-TOKEN` on every state-changing request; Angular's HttpClient does it by itself. CsrfCookieFilter loads
 * the token on every request, so any first call (e.g. GET /auth/csrf) sets the cookie. The OAuth token and
 * revocation endpoints are exempt: they use no cookie (PKCE + DPoP instead), so there is nothing to forge; so is the
 * desktop app's backup service (/backup/v1: DPoP access tokens, checked by BackupAuthFilter).
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, SessionRepository sessions, SessionCookies cookies,
            AlexProperties properties, Clock clock) throws Exception {
        CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepository.setCookiePath("/");
        csrfRepository.setCookieCustomizer(c -> c.secure(properties.session().secure()).sameSite("Lax"));
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();

        http
                .csrf(csrf -> csrf.csrfTokenRepository(csrfRepository).csrfTokenRequestHandler(csrfHandler)
                        // The session cookie authenticates every request (SessionAuthenticationFilter, stateless): the
                        // default CsrfAuthenticationStrategy would take each one for a new login and clear the
                        // XSRF-TOKEN cookie, so the next POST (e.g. /oauth/authorize after /oauth/authorize/check)
                        // would carry no token. The token outlives the requests of a session.
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                        .ignoringRequestMatchers("/oauth/token", "/oauth/revoke", "/backup/v1/**", "/desktop/v1/**",
                                "/desktop/llm/v1/**", "/payments/webhook/**", "/payments/fake/**"))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .addFilterBefore(new SessionAuthenticationFilter(sessions, cookies, properties, clock),
                        AnonymousAuthenticationFilter.class)
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        // the emailed deletion link may be opened on another device: the token is the proof
                        .requestMatchers("/account/deletion/confirm").permitAll()
                        .requestMatchers("/account/**", "/auth/logout", "/auth/otp/**", "/oauth/authorize",
                                "/oauth/authorize/check")
                        .authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problem(res, 401, "UNAUTHENTICATED", "Log in first."))
                        .accessDeniedHandler((req, res, ex) -> {
                            if (ex instanceof CsrfException) {
                                problem(res, 403, "CSRF_FAILED", "Missing or invalid X-XSRF-TOKEN header.");
                            } else {
                                problem(res, 403, "FORBIDDEN", "You are not allowed to do this.");
                            }
                        }))
                .headers(h -> h
                        .frameOptions(f -> f.deny())
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)));
        return http.build();
    }

    /** Loads the (deferred) CSRF token on every request, so the XSRF-TOKEN cookie is set whenever it is missing. */
    static final class CsrfCookieFilter extends org.springframework.web.filter.OncePerRequestFilter {
        @Override
        protected void doFilterInternal(jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                jakarta.servlet.FilterChain chain) throws jakarta.servlet.ServletException, IOException {
            CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (token != null) {
                token.getToken();
            }
            chain.doFilter(request, response);
        }
    }

    /** No username/password authentication through Spring Security (and no generated default user). */
    @Bean
    UserDetailsService noUserDetails() {
        return username -> {
            throw new UsernameNotFoundException("not used");
        };
    }

    static void problem(HttpServletResponse response, int status, String code, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("{\"type\":\"about:blank\",\"status\":" + status + ",\"code\":\"" + code
                + "\",\"detail\":\"" + detail + "\"}");
    }
}
