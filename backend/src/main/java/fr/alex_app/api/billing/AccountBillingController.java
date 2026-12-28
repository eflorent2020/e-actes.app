package fr.alex_app.api.billing;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.billing.checkout.CheckoutService;
import fr.alex_app.api.billing.invoicing.InvoiceService;
import fr.alex_app.api.billing.subscription.SubscriptionService;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.security.AuthUser;

/**
 * The account's purchases (CONCEPTION-facturation.md §F15): checkout, orders, subscriptions (change of level,
 * scheduled downgrade, portal), invoices for their holder only. No provider identifier is ever shown.
 */
@RestController
@RequestMapping("/account/billing")
class AccountBillingController {

    /**
     * `subject`: the descriptions of the lines (« Cabinet — IA Essentiel · janvier 2027 ») ; a credit note names the
     * invoice it corrects (`correctsInvoiceId`, `correctsNumber`).
     */
    record InvoiceView(UUID id, String number, String kind, int totalHtCents, int totalVatCents, int totalTtcCents,
            java.time.Instant issuedAt, java.time.Instant paidAt, java.time.Instant periodStart,
            java.time.Instant periodEnd, String subject, UUID correctsInvoiceId, String correctsNumber) {
    }

    private final CheckoutService checkout;
    private final SubscriptionService subscriptions;
    private final InvoiceService invoices;

    AccountBillingController(CheckoutService checkout, SubscriptionService subscriptions, InvoiceService invoices) {
        this.checkout = checkout;
        this.subscriptions = subscriptions;
        this.invoices = invoices;
    }

    @PostMapping("/checkout")
    ResponseEntity<CheckoutService.CheckoutResponse> checkout(@AuthenticationPrincipal AuthUser user,
            @RequestBody CheckoutService.CheckoutRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(checkout.checkout(user.id(), user.roles(), body));
    }

    @GetMapping("/orders")
    List<CheckoutService.OrderView> orders(@AuthenticationPrincipal AuthUser user) {
        return checkout.forUser(user.id());
    }

    @GetMapping("/orders/{orderId}")
    CheckoutService.OrderView order(@AuthenticationPrincipal AuthUser user, @PathVariable UUID orderId) {
        return checkout.forUser(user.id(), orderId);
    }

    @GetMapping("/subscriptions")
    List<SubscriptionService.View> subscriptions(@AuthenticationPrincipal AuthUser user) {
        return subscriptions.forUser(user.id());
    }

    @PostMapping("/subscriptions/{subscriptionId}/change")
    SubscriptionService.Change change(@AuthenticationPrincipal AuthUser user, @PathVariable UUID subscriptionId,
            @RequestBody SubscriptionService.ChangeRequest body) {
        return subscriptions.change(user.id(), user.roles(), subscriptionId, body);
    }

    @DeleteMapping("/subscriptions/{subscriptionId}/pending-change")
    SubscriptionService.View cancelPendingChange(@AuthenticationPrincipal AuthUser user,
            @PathVariable UUID subscriptionId) {
        return subscriptions.cancelPendingChange(user.id(), subscriptionId);
    }

    @PostMapping("/portal")
    Map<String, String> portal(@AuthenticationPrincipal AuthUser user) {
        return Map.of("url", subscriptions.portal(user.id(), user.roles()));
    }

    @GetMapping("/invoices")
    List<InvoiceView> invoices(@AuthenticationPrincipal AuthUser user) {
        var summaries = invoices.summariesForUser(user.id());
        return invoices.forUser(user.id()).stream().map(i -> {
            var s = summaries.getOrDefault(i.id(), new InvoiceService.Summary(null, null, null));
            return new InvoiceView(i.id(), i.number(), i.kind(), i.totalHtCents(), i.totalVatCents(),
                    i.totalTtcCents(), i.issuedAt(), i.paidAt(), i.periodStart(), i.periodEnd(), s.subject(),
                    s.correctsInvoiceId(), s.correctsNumber());
        }).toList();
    }

    /** The PDF to its holder only (404 otherwise: no hint that the invoice exists). */
    @GetMapping("/invoices/{invoiceId}.pdf")
    ResponseEntity<byte[]> pdf(@AuthenticationPrincipal AuthUser user, @PathVariable UUID invoiceId) {
        InvoiceService.InvoiceRow row = invoices.find(invoiceId).filter(i -> user.id().equals(i.userId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such invoice."));
        return pdfResponse(row.number(), invoices.pdf(invoiceId));
    }

    static ResponseEntity<byte[]> pdfResponse(String number, byte[] pdf) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + number + ".pdf\"")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(pdf);
    }
}
