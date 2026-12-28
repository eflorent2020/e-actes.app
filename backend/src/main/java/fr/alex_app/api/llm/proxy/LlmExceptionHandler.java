package fr.alex_app.api.llm.proxy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import fr.alex_app.api.llm.OpenAiErrors;
import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;

/** Errors of /llm/v1/** in the OpenAI format (§4.5), with `x-should-retry`. */
@RestControllerAdvice(assignableTypes = LlmApiController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class LlmExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(LlmExceptionHandler.class);

    @ExceptionHandler(OpenAiException.class)
    ResponseEntity<Object> openAi(OpenAiException e) {
        ResponseEntity.BodyBuilder r = ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_JSON)
                .header("x-should-retry", Boolean.toString(e.retry())).header("Cache-Control", "no-store");
        if (e.retryAfterSeconds() != null) {
            r.header("Retry-After", Long.toString(e.retryAfterSeconds()));
        }
        return r.body(OpenAiErrors.body(e.code(), e.type(), e.getMessage(), null));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Object> unreadable(HttpMessageNotReadableException e) {
        return openAi(OpenAiErrors.invalidRequest("The body must be a JSON object."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception e) {
        log.error("router: unexpected error", e);
        return openAi(new OpenAiException(HttpStatus.INTERNAL_SERVER_ERROR, "server_error", "server_error",
                "Unexpected error.", false, null));
    }
}
