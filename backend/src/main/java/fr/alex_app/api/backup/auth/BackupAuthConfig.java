package fr.alex_app.api.backup.auth;

import java.time.Clock;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import fr.alex_app.api.backup.BackupProperties;
import fr.alex_app.api.config.EactesProperties;

/** {@link BackupAuthFilter} on /backup/v1/* only (the site's routes keep their session cookie and CSRF). */
@Configuration(proxyBeanMethods = false)
class BackupAuthConfig {

    @Bean
    FilterRegistrationBean<BackupAuthFilter> backupAuthFilter(BackupTokenVerifier verifier, EactesProperties eactes, JdbcClient jdbc,
            BackupProperties properties, Clock clock) {
        FilterRegistrationBean<BackupAuthFilter> registration = new FilterRegistrationBean<>(
                new BackupAuthFilter(verifier, eactes.oauth().issuer(), jdbc, properties, clock));
        registration.addUrlPatterns("/backup/v1/*");
        registration.setName("backupAuthFilter");
        return registration;
    }
}
