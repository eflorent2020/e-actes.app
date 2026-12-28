package fr.alex_app.api.llm;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;

import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Errors of /llm/v1/** in the OpenAI format (CONCEPTION-model-router.md §4.5), not RFC 9457:
 * `{"error":{"message","type","param","code"}}`, with `x-should-retry` so the OpenAI SDKs do not retry what the
 * router already retried or what cannot succeed.
 */
public final class OpenAiErrors {

    /** An error a /llm/v1 handler throws; written by LlmExceptionHandler. */
    public static class OpenAiException extends RuntimeException {
        private final HttpStatus status;
        private final String code;
        private final String type;
        private final boolean retry;
        private final Long retryAfterSeconds;

        public OpenAiException(HttpStatus status, String code, String type, String message, boolean retry,
                Long retryAfterSeconds) {
            super(message);
            this.status = status;
            this.code = code;
            this.type = type;
            this.retry = retry;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public HttpStatus status() {
            return status;
        }

        public String code() {
            return code;
        }

        public String type() {
            return type;
        }

        public boolean retry() {
            return retry;
        }

        public Long retryAfterSeconds() {
            return retryAfterSeconds;
        }
    }

    private OpenAiErrors() {
    }

    public static OpenAiException invalidApiKey() {
        return new OpenAiException(HttpStatus.UNAUTHORIZED, "invalid_api_key", "invalid_request_error",
                "Invalid, revoked or expired API key.", false, null);
    }

    public static OpenAiException accessRequired() {
        return new OpenAiException(HttpStatus.FORBIDDEN, "llm_access_required", "invalid_request_error",
                "This account has no AI subscription: use your own provider key (BYOK) or subscribe.", false, null);
    }

    public static OpenAiException invalidRequest(String message) {
        return new OpenAiException(HttpStatus.BAD_REQUEST, "invalid_request_error", "invalid_request_error", message,
                false, null);
    }

    public static Map<String, Object> body(String code, String type, String message, String param) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("message", message);
        error.put("type", type);
        error.put("param", param);
        error.put("code", code);
        return Map.of("error", error);
    }

    public static void write(HttpServletResponse response, JsonMapper json, OpenAiException e) throws IOException {
        response.setStatus(e.status().value());
        response.setContentType("application/json");
        response.setHeader("x-should-retry", Boolean.toString(e.retry()));
        if (e.retryAfterSeconds() != null) {
            response.setHeader("Retry-After", Long.toString(e.retryAfterSeconds()));
        }
        response.setHeader("Cache-Control", "no-store");
        response.getWriter().write(json.writeValueAsString(body(e.code(), e.type(), e.getMessage(), null)));
    }
}
