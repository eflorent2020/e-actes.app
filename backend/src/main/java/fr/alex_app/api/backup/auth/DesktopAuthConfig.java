package fr.alex_app.api.backup.auth;

import java.time.Clock;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import fr.alex_app.api.backup.BackupProperties;
import fr.alex_app.api.config.EactesProperties;
import fr.alex_app.api.oauth.SigningKeys;

/**
 * The account as a resource of the desktop app (DESIGN.md §4): /desktop/v1/* with a DPoP token for
 * {@value #RESOURCE} (scope {@value #SCOPE}), the same checks as the backup (live device on every request, plugin
 * version). Lets the plugin keep the account's billing identity in step with its settings.
 */
@Configuration(proxyBeanMethods = false)
class DesktopAuthConfig {

    static final String RESOURCE = "https://api.alex-app.fr/account";
    static final String SCOPE = "account:billing";

    @Bean
    FilterRegistrationBean<BackupAuthFilter> desktopAuthFilter(SigningKeys keys, EactesProperties properties, JdbcClient jdbc,
            BackupProperties backup, Clock clock) {
        BackupTokenVerifier verifier = new BackupTokenVerifier(keys, properties, RESOURCE, SCOPE, clock);
        FilterRegistrationBean<BackupAuthFilter> registration = new FilterRegistrationBean<>(
                new BackupAuthFilter(verifier, properties.oauth().issuer(), jdbc, backup, clock));
        registration.addUrlPatterns("/desktop/v1/*");
        registration.setName("desktopAuthFilter");
        return registration;
    }
}
