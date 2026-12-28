package fr.alex_app.api.billing.catalog;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;

/** The catalogue for the site: public for the sales page, per account once logged in (§F15). */
@RestController
class CatalogController {

    /** Whether the sales page may offer to subscribe (false while payments are closed: 503 BILLING_DISABLED). */
    record BillingStatus(boolean paymentsOpen) {
    }

    private final CatalogService catalog;
    private final fr.alex_app.api.billing.payments.Payments payments;

    CatalogController(CatalogService catalog, fr.alex_app.api.billing.payments.Payments payments) {
        this.catalog = catalog;
        this.payments = payments;
    }

    @GetMapping("/billing/status")
    ResponseEntity<BillingStatus> status() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(1)).cachePublic())
                .body(new BillingStatus(payments.optional().isPresent()));
    }

    @GetMapping("/billing/catalog")
    ResponseEntity<List<CatalogService.PublicProduct>> publicCatalog() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(5)).cachePublic())
                .body(catalog.publicCatalog());
    }

    @GetMapping("/account/billing/products")
    List<CatalogService.AccountProduct> forAccount(@AuthenticationPrincipal AuthUser user) {
        return catalog.forAccount(user.roles());
    }
}
