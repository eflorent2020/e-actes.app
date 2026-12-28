package fr.alex_app.api.llm.auth;

import java.util.List;
import java.util.UUID;

/** Who calls /llm/v1/** (LlmKeyFilter): the account, the key and its own limits. */
public record LlmCaller(UUID userId, String email, List<String> roles, UUID keyId, ApiKeyRepository.Kind kind,
        UUID grantId, Long keyMonthlyBudgetMicroEur, List<String> keyAllowedRoutes, String keyName, String keyPrefix) {

    public static final String ATTRIBUTE = LlmCaller.class.getName();

    public static LlmCaller of(jakarta.servlet.http.HttpServletRequest request) {
        if (!(request.getAttribute(ATTRIBUTE) instanceof LlmCaller c)) {
            throw new IllegalStateException("/llm/v1 route without LlmKeyFilter");
        }
        return c;
    }
}
