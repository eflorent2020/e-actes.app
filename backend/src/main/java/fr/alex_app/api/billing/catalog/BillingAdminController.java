package fr.alex_app.api.billing.catalog;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.otp.SensitiveAdminAction;

/** Products and prices (CONCEPTION-facturation.md §F13, §F15). */
@RestController
@RequestMapping("/admin/billing")
class BillingAdminController {

    private final CatalogService catalog;

    BillingAdminController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/products")
    List<CatalogService.AdminProduct> products() {
        return catalog.adminList();
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    @SensitiveAdminAction("create a product")
    CatalogService.AdminProduct create(@AuthenticationPrincipal AuthUser user,
            @RequestBody CatalogService.ProductRequest body) {
        return catalog.create(user.id(), body);
    }

    @GetMapping("/products/{productId}")
    CatalogService.AdminProduct product(@PathVariable UUID productId) {
        return catalog.adminGet(productId);
    }

    @PatchMapping("/products/{productId}")
    @SensitiveAdminAction("change a product")
    CatalogService.AdminProduct update(@AuthenticationPrincipal AuthUser user, @PathVariable UUID productId,
            @RequestBody CatalogService.ProductRequest body) {
        return catalog.update(user.id(), productId, body);
    }

    @PostMapping("/products/{productId}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    @SensitiveAdminAction("add a price")
    CatalogService.AdminProduct addPrice(@AuthenticationPrincipal AuthUser user, @PathVariable UUID productId,
            @RequestBody CatalogService.PriceRequest body) {
        return catalog.addPrice(user.id(), productId, body);
    }

    @PatchMapping("/prices/{priceId}")
    @SensitiveAdminAction("activate or deactivate a price")
    CatalogService.AdminProduct updatePrice(@AuthenticationPrincipal AuthUser user, @PathVariable UUID priceId,
            @RequestBody CatalogService.PriceRequest body) {
        return catalog.updatePrice(user.id(), priceId, body);
    }
}
