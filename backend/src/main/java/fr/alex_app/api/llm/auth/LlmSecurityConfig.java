package fr.alex_app.api.llm.auth;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

import tools.jackson.databind.json.JsonMapper;

/**
 * /llm/v1/**: its own chain, before the site's (CONCEPTION-model-router.md §4.1): API keys only, no cookie, no CSRF
 * (nothing a browser could forge: the key is a header the page would have to know).
 */
@Configuration(proxyBeanMethods = false)
class LlmSecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain llmApi(HttpSecurity http, ApiKeyRepository keys, JsonMapper json, Clock clock)
            throws Exception {
        http.securityMatcher("/llm/v1/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .addFilterBefore(new LlmKeyFilter(keys, json, clock), AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .headers(h -> h.frameOptions(f -> f.deny()));
        return http.build();
    }
}
