package fr.alex_app.api.backup.auth;

import java.time.Clock;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import fr.alex_app.api.backup.BackupProperties;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.oauth.SigningKeys;

/**
 * The model router as a resource of the desktop app (CONCEPTION-model-router.md §19.3): /desktop/llm/v1/* with a
 * DPoP token for {@value #RESOURCE} (scope {@value #SCOPE}, role LLM_ROUTER), the same checks as the backup (live
 * device on every request, plugin version).
 */
@Configuration(proxyBeanMethods = false)
class LlmDesktopAuthConfig {

    static final String RESOURCE = "https://api.alex-app.fr/llm";
    static final String SCOPE = "llm:keys";

    @Bean
    FilterRegistrationBean<BackupAuthFilter> llmDesktopAuthFilter(SigningKeys keys, AlexProperties properties,
            JdbcClient jdbc, BackupProperties backup, Clock clock) {
        BackupTokenVerifier verifier = new BackupTokenVerifier(keys, properties, RESOURCE, SCOPE, clock);
        FilterRegistrationBean<BackupAuthFilter> registration = new FilterRegistrationBean<>(
                new BackupAuthFilter(verifier, properties.oauth().issuer(), jdbc, backup, clock));
        registration.addUrlPatterns("/desktop/llm/v1/*");
        registration.setName("llmDesktopAuthFilter");
        return registration;
    }
}
