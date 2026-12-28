package fr.alex_app.api.billing.payments;

import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * The fake provider's own pages and test commands (CONCEPTION-facturation.md §F8), registered only with
 * a `fake` channel (development, tests; live or test channel): the payment page (Pay / Refuse / Abandon / SEPA), the portal,
 * and the recurring cases (convert, renew, past-due, cancel, action-required, processing, disputes), each one
 * sending the same signed event a real provider would.
 */
@RestController
@ConditionalOnExpression("'${alex.billing.provider:}' == 'fake' or '${alex.billing.test.provider:}' == 'fake'")
class FakeProviderController {

    private final Payments payments;

    FakeProviderController(Payments payments) {
        this.payments = payments;
    }

    /** The fake of the channel that holds this checkout, subscription or payment. */
    private FakeProvider fake(String id) {
        return payments.all().stream().filter(FakeProvider.class::isInstance).map(FakeProvider.class::cast)
                .filter(f -> f.owns(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown " + id));
    }

    @GetMapping(path = "/payments/fake/checkout/{checkoutId}", produces = MediaType.TEXT_HTML_VALUE)
    String page(@PathVariable String checkoutId) {
        String id = HtmlUtils.htmlEscape(checkoutId);
        StringBuilder html = new StringBuilder("<!doctype html><meta charset=utf-8><title>Paiement de test</title>")
                .append("<h1>Paiement de test (aucun argent)</h1><p>Session ").append(id).append("</p>");
        for (String[] a : new String[][] {{"pay", "Payer"}, {"refuse", "Refuser"}, {"abandon", "Abandonner"},
                {"sepa", "Prélèvement SEPA en cours"}}) {
            html.append("<form method=post action=\"").append(id).append('/').append(a[0]).append("\"><button>")
                    .append(a[1]).append("</button></form>");
        }
        return html.toString();
    }

    @PostMapping("/payments/fake/checkout/{checkoutId}/{action}")
    Map<String, String> checkout(@PathVariable String checkoutId, @PathVariable String action) {
        fake(checkoutId).checkoutAction(checkoutId, action);
        return Map.of("status", "SENT");
    }

    @PostMapping("/payments/fake/subscriptions/{subscriptionId}/{action}")
    Map<String, String> subscription(@PathVariable String subscriptionId, @PathVariable String action) {
        fake(subscriptionId).subscriptionAction(subscriptionId, action);
        return Map.of("status", "SENT");
    }

    @PostMapping("/payments/fake/payments/{paymentId}/{action}")
    Map<String, String> payment(@PathVariable String paymentId, @PathVariable String action) {
        fake(paymentId).paymentAction(paymentId, action);
        return Map.of("status", "SENT");
    }

    @GetMapping(path = "/payments/fake/portal/{customerId}", produces = MediaType.TEXT_HTML_VALUE)
    String portal(@PathVariable String customerId) {
        return "<!doctype html><meta charset=utf-8><title>Espace client de test</title><h1>Espace client de test</h1><p>"
                + HtmlUtils.htmlEscape(customerId) + "</p>";
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> unknown(IllegalArgumentException e) {
        return ResponseEntity.status(404).body(Map.of("status", "UNKNOWN", "detail", String.valueOf(e.getMessage())));
    }

    @ExceptionHandler(PaymentEventProcessor.ProcessingFailed.class)
    ResponseEntity<Map<String, String>> failed(PaymentEventProcessor.ProcessingFailed e) {
        return ResponseEntity.status(500).body(Map.of("status", "FAILED", "detail", String.valueOf(e.getMessage())));
    }
}
