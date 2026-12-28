package fr.alex_app.api.common;

import java.time.Duration;
import java.util.List;

import org.springframework.http.HttpStatus;

/**
 * An error answered as RFC 9457 problem details with a stable `code` (the Problem schema of openapi.yaml).
 * Runtime exception: thrown inside a @Transactional method, it also rolls the transaction back.
 */
public class ApiException extends RuntimeException {

    public record FieldError(String field, String code, String message) {
    }

    private final HttpStatus status;
    private final String code;
    private final List<FieldError> errors;
    private final Duration retryAfter;

    public ApiException(HttpStatus status, String code, String detail) {
        this(status, code, detail, List.of(), null);
    }

    private ApiException(HttpStatus status, String code, String detail, List<FieldError> errors, Duration retryAfter) {
        super(detail);
        this.status = status;
        this.code = code;
        this.errors = errors;
        this.retryAfter = retryAfter;
    }

    public static ApiException validation(String field, String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message,
                List.of(new FieldError(field, code, message)), null);
    }

    /** Several field errors at once (every field checked before answering). */
    public static ApiException validation(List<FieldError> errors) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", errors.get(0).message(), List.copyOf(errors),
                null);
    }

    public static ApiException rateLimited(Duration retryAfter) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many attempts, try again later.",
                List.of(), retryAfter);
    }

    /** 429 with a code of its own (e.g. a locked second factor) and Retry-After. */
    public static ApiException tooManyRequests(String code, String detail, Duration retryAfter) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, code, detail, List.of(), retryAfter);
    }

    public static ApiException invalidToken() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TOKEN",
                "This link is invalid, already used or expired. Ask for a new one.");
    }

    public static ApiException unauthenticated() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Log in first.");
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public List<FieldError> errors() {
        return errors;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
