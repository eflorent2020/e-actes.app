package fr.alex_app.api.billing.payments;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

/**
 * POST /payments/webhook/{provider} (CONCEPTION-facturation.md §F8): public, outside sessions and CSRF, the body
 * kept raw for the signature. 400 when it does not verify (nothing written), 2xx once processed or ignored, 5xx
 * when processing failed (the provider retries).
 */
@RestController
class PaymentWebhookController {

    private final PaymentEventProcessor processor;

    PaymentWebhookController(PaymentEventProcessor processor) {
        this.processor = processor;
    }

    @PostMapping(path = "/payments/webhook/{provider}", consumes = "*/*")
    ResponseEntity<Map<String, String>> receive(@PathVariable String provider, @RequestBody byte[] body,
            HttpServletRequest request) {
        Map<String, String> headers = new HashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name.toLowerCase(java.util.Locale.ROOT), request.getHeader(name));
        }
        try {
            String status = processor.receive(provider, new String(body, StandardCharsets.UTF_8), headers);
            return ResponseEntity.ok(Map.of("status", status));
        } catch (PaymentEventProcessor.BadSignature e) {
            return ResponseEntity.badRequest().body(Map.of("status", "BAD_SIGNATURE"));
        } catch (PaymentEventProcessor.ProcessingFailed e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("status", "FAILED"));
        }
    }
}
