package fr.alex_app.api.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The administrators' second factor (CONCEPTION-admin-otp.md): `alex.admin-mfa` in application.yml. The master key
 * (32 bytes, base64) encrypts the TOTP secrets; it comes from the environment (ALEX_OTP_MASTER_KEY).
 */
@ConfigurationProperties("alex.admin-mfa")
public record AdminMfaProperties(
        boolean required,
        String masterKey,
        String keyId,
        Duration maxAge,
        Duration stepUpTtl,
        Duration enrollmentTtl,
        int maxFailures,
        Duration failureWindow,
        Duration lockDuration) {
}
