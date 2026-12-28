package fr.alex_app.api.billing.admin;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.billing.catalog.BillingPrice;
import fr.alex_app.api.billing.catalog.ProductRepository;
import fr.alex_app.api.billing.checkout.CheckoutService;
import fr.alex_app.api.billing.checkout.OrderRepository;
import fr.alex_app.api.billing.einvoicing.EInvoicingService;
import fr.alex_app.api.billing.invoicing.InvoiceService;
import fr.alex_app.api.billing.payments.PaymentEventProcessor;
import fr.alex_app.api.billing.payments.Payments;
import fr.alex_app.api.billing.reporting.BillingDashboard;
import fr.alex_app.api.billing.subscription.SubscriptionRepository;
import fr.alex_app.api.billing.subscription.SubscriptionService;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.otp.SensitiveAdminAction;

/**
 * The billing's administration (CONCEPTION-facturation.md §F13, §F15): subscriptions, trials, orders and refunds,
 * invoices (never changed: credit notes only), the seller, the e-invoicing platform, payment events, the provider,
 * the dashboard. The sensitive actions need a fresh TOTP code and are told to every admin.
 */
@RestController
class BillingOpsAdminController {

    record CreditNoteRequest(Integer amountCents, String reason) {
    }

    record TrialResetRequest(String reason) {
    }

    record OrderDetail(OrderRepository.Order order, UUID invoiceId, List<Map<String, Object>> events) {
    }

    private final SubscriptionRepository subscriptionRows;
    private final SubscriptionService subscriptions;
    private final OrderRepository orders;
    private final CheckoutService checkout;
    private final InvoiceService invoices;
    private final EInvoicingService einvoicing;
    private final PaymentEventProcessor processor;
    private final Payments payments;
    private final fr.alex_app.api.billing.catalog.CatalogSync catalogSync;
    private final TestDataPurge testData;
    private final ProductRepository products;
    private final BillingDashboard dashboard;
    private final AdminEvents events;
    private final JdbcClient jdbc;
    private final Clock clock;

    BillingOpsAdminController(SubscriptionRepository subscriptionRows, SubscriptionService subscriptions,
            OrderRepository orders, CheckoutService checkout, InvoiceService invoices, EInvoicingService einvoicing,
            PaymentEventProcessor processor, Payments payments, fr.alex_app.api.billing.catalog.CatalogSync catalogSync,
            TestDataPurge testData,            ProductRepository products, BillingDashboard dashboard,
            AdminEvents events, JdbcClient jdbc, Clock clock) {
        this.subscriptionRows = subscriptionRows;
        this.subscriptions = subscriptions;
        this.orders = orders;
        this.checkout = checkout;
        this.invoices = invoices;
        this.einvoicing = einvoicing;
        this.processor = processor;
        this.payments = payments;
        this.catalogSync = catalogSync;
        this.testData = testData;
        this.products = products;
        this.dashboard = dashboard;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ subscriptions and trials

    @GetMapping("/admin/billing/subscriptions")
    List<SubscriptionRepository.Subscription> subscriptions(@RequestParam(required = false) String status,
            @RequestParam(required = false) UUID product, @RequestParam(required = false) UUID userId) {
        return subscriptionRows.search(status, product, userId);
    }

    @GetMapping("/admin/users/{userId}/subscriptions")
    List<SubscriptionRepository.Subscription> userSubscriptions(@PathVariable UUID userId) {
        return subscriptionRows.search(null, null, userId);
    }

    @PostMapping("/admin/billing/subscriptions/{subscriptionId}/cancel")
    @SensitiveAdminAction("cancel a subscription")
    SubscriptionService.View cancel(@AuthenticationPrincipal AuthUser user, @PathVariable UUID subscriptionId,
            @RequestBody(required = false) SubscriptionService.CancelRequest body) {
        return subscriptions.adminCancel(user.id(), subscriptionId, body);
    }

    @PostMapping("/admin/billing/subscriptions/{subscriptionId}/extend-trial")
    @SensitiveAdminAction("extend a trial")
    SubscriptionService.View extendTrial(@AuthenticationPrincipal AuthUser user, @PathVariable UUID subscriptionId,
            @RequestBody SubscriptionService.ExtendTrialRequest body) {
        return subscriptions.extendTrial(user.id(), subscriptionId, body);
    }

    @PostMapping("/admin/billing/products/{productId}/migrate-subscribers")
    @SensitiveAdminAction("move the subscribers of a product to a new price")
    Map<String, Object> migrate(@AuthenticationPrincipal AuthUser user, @PathVariable UUID productId,
            @RequestBody SubscriptionService.MigrateRequest body) {
        return subscriptions.migrate(user.id(), productId, body);
    }

    @GetMapping("/admin/billing/trials")
    List<SubscriptionRepository.Trial> trials(@RequestParam(required = false) String siren) {
        return subscriptionRows.trials(siren);
    }

    @DeleteMapping("/admin/billing/trials/{trialId}")
    @SensitiveAdminAction("allow a new trial")
    @Transactional
    ResponseEntity<Void> resetTrial(@AuthenticationPrincipal AuthUser user, @PathVariable UUID trialId,
            @RequestBody(required = false) TrialResetRequest body) {
        if (body == null || body.reason() == null || body.reason().isBlank()) {
            throw ApiException.validation("reason", "REQUIRED", "Why a new trial is allowed.");
        }
        Instant now = clock.instant();
        if (!subscriptionRows.resetTrial(trialId, user.id(), body.reason().strip(), now)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such trial in use.");
        }
        events.record(user.id(), "trial:" + trialId, "TRIAL_RESET", Map.of("reason", body.reason().strip()), now);
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------------ orders

    @GetMapping("/admin/billing/orders")
    List<OrderRepository.Order> orders(@RequestParam(required = false) String status,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID userId) {
        Instant end = to == null ? clock.instant().plusSeconds(1) : to;
        return orders.search(status, from == null ? end.minus(Duration.ofDays(366)) : from, end, userId);
    }

    @GetMapping("/admin/billing/orders/{orderId}")
    OrderDetail order(@PathVariable UUID orderId) {
        OrderRepository.Order o = orders.find(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such order."));
        List<Map<String, Object>> related = jdbc.sql("""
                SELECT provider, event_id, type, normalized, status, error, received_at, processed_at FROM payment_event
                WHERE payload->'data'->>'order' = :o OR payload->'data'->>'checkout' = :c
                   OR payload->'data'->>'payment' = :p
                ORDER BY received_at""")
                .param("o", o.id().toString()).param("c", String.valueOf(o.externalCheckoutId()))
                .param("p", String.valueOf(o.externalPaymentId())).query().listOfRows();
        return new OrderDetail(o, invoices.forOrder(o.id()).map(InvoiceService.InvoiceRow::id).orElse(null), related);
    }

    @PostMapping("/admin/billing/orders/{orderId}/refund")
    @SensitiveAdminAction("refund an order")
    OrderRepository.Order refund(@AuthenticationPrincipal AuthUser user, @PathVariable UUID orderId,
            @RequestBody CheckoutService.RefundRequest body) {
        checkout.refund(user.id(), orderId, body);
        return orders.find(orderId).orElseThrow();
    }

    // ------------------------------------------------------------------ invoices

    @GetMapping("/admin/billing/invoices")
    List<InvoiceService.InvoiceRow> invoices(@RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to, @RequestParam(required = false) String kind,
            @RequestParam(required = false) UUID userId) {
        Instant end = to == null ? clock.instant().plusSeconds(1) : to;
        return invoices.search(from == null ? end.minus(Duration.ofDays(366)) : from, end, kind, userId);
    }

    @GetMapping("/admin/billing/invoices/sequence-check")
    List<Map<String, Object>> sequenceCheck() {
        return invoices.sequenceCheck();
    }

    /** The accountant's export: one line per invoice or credit note (CSV, `;`, amounts in euros). */
    @GetMapping(path = "/admin/billing/invoices/export", produces = "text/csv")
    ResponseEntity<byte[]> export(@RequestParam Instant from, @RequestParam Instant to) {
        StringBuilder csv = new StringBuilder("number;kind;issued_at;buyer;siren;vat_number;ht;vat;ttc;corrects;paid_at\n");
        jdbc.sql("""
                SELECT i.number, i.kind, i.issued_at, i.buyer_snapshot->>'company' AS buyer,
                       i.buyer_snapshot->>'siren' AS siren, i.buyer_snapshot->>'vatNumber' AS vat_number,
                       i.total_ht_cents, i.total_vat_cents, i.total_ttc_cents, c.number AS corrects, i.paid_at
                FROM invoice i LEFT JOIN invoice c ON c.id = i.corrects_invoice_id
                WHERE i.livemode AND i.issued_at >= :from AND i.issued_at < :to ORDER BY i.number""")
                .param("from", ts(from)).param("to", ts(to)).query((rs, n) -> {
                    csv.append(rs.getString("number")).append(';').append(rs.getString("kind")).append(';')
                            .append(instant(rs, "issued_at")).append(';').append(cell(rs.getString("buyer"))).append(';')
                            .append(cell(rs.getString("siren"))).append(';').append(cell(rs.getString("vat_number")))
                            .append(';').append(euros(rs.getInt("total_ht_cents"))).append(';')
                            .append(euros(rs.getInt("total_vat_cents"))).append(';')
                            .append(euros(rs.getInt("total_ttc_cents"))).append(';')
                            .append(cell(rs.getString("corrects"))).append(';')
                            .append(instant(rs, "paid_at") == null ? "" : instant(rs, "paid_at")).append('\n');
                    return null;
                }).list();
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"factures.csv\"")
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/admin/billing/invoices/{invoiceId}")
    InvoiceService.InvoiceRow invoice(@PathVariable UUID invoiceId) {
        return invoices.find(invoiceId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such invoice."));
    }

    @GetMapping("/admin/billing/invoices/{invoiceId}.pdf")
    ResponseEntity<byte[]> invoicePdf(@PathVariable UUID invoiceId) {
        InvoiceService.InvoiceRow row = invoice(invoiceId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + row.number() + ".pdf\"")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(invoices.pdf(invoiceId));
    }

    @PostMapping("/admin/billing/invoices/{invoiceId}/credit-note")
    @ResponseStatus(HttpStatus.CREATED)
    @SensitiveAdminAction("issue a credit note")
    @Transactional
    InvoiceService.InvoiceRow creditNote(@AuthenticationPrincipal AuthUser user, @PathVariable UUID invoiceId,
            @RequestBody CreditNoteRequest body) {
        if (body == null || body.amountCents() == null) {
            throw ApiException.validation("amountCents", "REQUIRED", "The amount including VAT, in cents.");
        }
        if (body.reason() == null || body.reason().isBlank()) {
            throw ApiException.validation("reason", "REQUIRED", "Why the credit note.");
        }
        InvoiceService.InvoiceRow original = invoice(invoiceId);
        if (!"INVOICE".equals(original.kind())) {
            throw ApiException.validation("invoiceId", "NOT_AN_INVOICE", "A credit note corrects an invoice.");
        }
        InvoiceService.InvoiceRow note = invoices.creditNote(invoiceId, body.amountCents(), body.reason().strip());
        events.record(user.id(), "invoice:" + invoiceId, "CREDIT_NOTE_ISSUED", Map.of("number", note.number(),
                "amountCents", body.amountCents(), "reason", body.reason().strip()), clock.instant());
        return note;
    }

    // ------------------------------------------------------------------ the seller

    @GetMapping("/admin/billing/seller")
    List<InvoiceService.Seller> sellers() {
        return invoices.sellers();
    }

    @PostMapping("/admin/billing/seller")
    @ResponseStatus(HttpStatus.CREATED)
    @SensitiveAdminAction("change the seller's identity on invoices")
    InvoiceService.Seller addSeller(@AuthenticationPrincipal AuthUser user,
            @RequestBody InvoiceService.SellerRequest body) {
        return invoices.addSeller(user.id(), body);
    }

    /** A specimen with the current seller: no number taken, marked SPÉCIMEN. */
    @PostMapping("/admin/billing/seller/preview")
    ResponseEntity<byte[]> preview() {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"specimen.pdf\"").body(invoices.specimen());
    }

    // ------------------------------------------------------------------ e-invoicing platform

    @GetMapping("/admin/billing/einvoicing")
    List<EInvoicingService.Platform> platforms() {
        return einvoicing.list();
    }

    @PostMapping("/admin/billing/einvoicing")
    @ResponseStatus(HttpStatus.CREATED)
    EInvoicingService.Platform createPlatform(@AuthenticationPrincipal AuthUser user,
            @RequestBody EInvoicingService.PlatformRequest body) {
        return einvoicing.create(user.id(), body);
    }

    @PatchMapping("/admin/billing/einvoicing/{platformId}")
    EInvoicingService.Platform updatePlatform(@AuthenticationPrincipal AuthUser user, @PathVariable UUID platformId,
            @RequestBody EInvoicingService.PlatformRequest body) {
        return einvoicing.update(user.id(), platformId, body);
    }

    @PutMapping("/admin/billing/einvoicing/{platformId}/credentials")
    @SensitiveAdminAction("set the e-invoicing platform's credentials")
    EInvoicingService.Platform credentials(@AuthenticationPrincipal AuthUser user, @PathVariable UUID platformId,
            @RequestBody EInvoicingService.CredentialsRequest body) {
        return einvoicing.credentials(user.id(), platformId, body);
    }

    @PostMapping("/admin/billing/einvoicing/{platformId}/test")
    EInvoicingService.Platform testPlatform(@AuthenticationPrincipal AuthUser user, @PathVariable UUID platformId) {
        return einvoicing.test(user.id(), platformId);
    }

    @PostMapping("/admin/billing/einvoicing/{platformId}/activate")
    @SensitiveAdminAction("activate an e-invoicing platform")
    EInvoicingService.Platform activate(@AuthenticationPrincipal AuthUser user, @PathVariable UUID platformId) {
        return einvoicing.activate(user.id(), platformId);
    }

    // ------------------------------------------------------------------ payment events, provider, prices

    @GetMapping("/admin/billing/events")
    List<Map<String, Object>> paymentEvents(@RequestParam(required = false) String status,
            @RequestParam(required = false) String type, @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        Instant end = to == null ? clock.instant().plusSeconds(1) : to;
        return jdbc.sql("""
                SELECT provider, event_id, type, normalized, status, error, received_at, processed_at FROM payment_event
                WHERE received_at >= :from AND received_at < :to AND (CAST(:s AS text) IS NULL OR status = :s)
                  AND (CAST(:t AS text) IS NULL OR type = :t OR normalized = :t)
                ORDER BY received_at DESC LIMIT 1000""")
                .param("from", ts(from == null ? end.minus(Duration.ofDays(31)) : from)).param("to", ts(end))
                .param("s", status).param("t", type).query().listOfRows();
    }

    @GetMapping("/admin/billing/events/{provider}/{eventId}")
    Map<String, Object> paymentEvent(@PathVariable String provider, @PathVariable String eventId) {
        return jdbc.sql("""
                SELECT provider, event_id, type, normalized, status, error, received_at, processed_at, payload::text AS payload
                FROM payment_event WHERE provider = :p AND event_id = :e""")
                .param("p", provider.toUpperCase(java.util.Locale.ROOT)).param("e", eventId).query().listOfRows()
                .stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such event."));
    }

    @PostMapping("/admin/billing/events/{provider}/{eventId}/replay")
    Map<String, String> replay(@AuthenticationPrincipal AuthUser user, @PathVariable String provider,
            @PathVariable String eventId) {
        String status;
        try {
            status = processor.replay(provider, eventId);
        } catch (PaymentEventProcessor.ProcessingFailed e) {
            status = "FAILED";
        }
        events.record(user.id(), "payment-event:" + provider + "/" + eventId, "EVENT_REPLAYED", Map.of("status", status),
                clock.instant());
        return Map.of("status", status);
    }

    /** Each channel that is on (live, test): key valid, webhook declared on its URL with the right version and events. */
    @PostMapping("/admin/billing/provider/test")
    Map<String, Object> providerTest() {
        Map<String, Object> out = new LinkedHashMap<>();
        payments.live().ifPresent(p -> out.put("live", p.healthCheck()));
        payments.test().ifPresent(p -> out.put("test", p.healthCheck()));
        out.put("ok", !out.isEmpty() && out.values().stream()
                .allMatch(v -> Boolean.TRUE.equals(((Map<?, ?>) v).get("ok"))));
        return out;
    }

    /** The price at the provider against ours, on each channel: amount VAT included, currency, interval, active. */
    @PostMapping("/admin/billing/prices/{priceId}/check")
    Map<String, Object> checkPrice(@PathVariable UUID priceId) {
        BillingPrice price = products.price(priceId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such price."));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("priceId", priceId);
        for (var channel : payments.all()) {
            String ref = price.ref(channel.live());
            Map<String, Object> remote = ref == null ? Map.of() : channel.checkPrice(ref);
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("externalPriceRef", ref);
            line.put("provider", remote);
            line.put("differences", PriceCheck.differences(price, ref, remote));
            out.put(channel.live() ? "live" : "test", line);
        }
        return out;
    }

    /** Purge of the test channel's data (rights withdrawn, test invoices and numbering deleted); live untouched. */
    @PostMapping("/admin/billing/test-data/purge")
    @SensitiveAdminAction("purge the test payments' data")
    Map<String, Object> purgeTestData(@AuthenticationPrincipal AuthUser user) {
        return testData.purge(user.id());
    }

    /** The providers' catalogues brought in step with ours (prices created where missing, then compared). */
    @PostMapping("/admin/billing/catalog/reconcile")
    @SensitiveAdminAction("bring the payment providers' catalogues in step")
    List<Map<String, Object>> reconcile() {
        return catalogSync.reconcile();
    }

    @GetMapping("/admin/billing/dashboard")
    Map<String, Object> dashboard(@RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        Instant end = to == null ? clock.instant().plusSeconds(1) : to;
        return dashboard.dashboard(from == null ? end.minus(Duration.ofDays(366)) : from, end);
    }

    private static String cell(String v) {
        return v == null ? "" : v.replace(';', ',').replace('\n', ' ');
    }

    private static String euros(int cents) {
        return java.math.BigDecimal.valueOf(cents).movePointLeft(2).toPlainString();
    }
}
