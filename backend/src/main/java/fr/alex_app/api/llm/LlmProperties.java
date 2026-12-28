package fr.alex_app.api.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The model router's infrastructure settings (`alex.llm`, CONCEPTION-model-router.md): the master key that encrypts
 * the providers' API keys (32 bytes, base64, ALEX_LLM_MASTER_KEY), whether `/llm/v1/**` answers at all, and the
 * upstream URL guard (`STRICT` in production: https and public addresses only; `OFF` for tests against a local
 * fake provider). Business settings live in app_setting.
 */
@ConfigurationProperties("alex.llm")
public record LlmProperties(boolean enabled, String masterKey, String keyId, UpstreamGuard upstreamGuard) {

    public enum UpstreamGuard {
        STRICT, OFF
    }
}
