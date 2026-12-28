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

    private final CatalogService catalog;

    CatalogController(CatalogService catalog) {
        this.catalog = catalog;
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
