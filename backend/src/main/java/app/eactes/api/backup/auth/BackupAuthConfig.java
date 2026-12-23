package app.eactes.api.backup.auth;

import java.time.Clock;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import app.eactes.api.backup.BackupProperties;
import app.eactes.api.config.EactesProperties;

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
