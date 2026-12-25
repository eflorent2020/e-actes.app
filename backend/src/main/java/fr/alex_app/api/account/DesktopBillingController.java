package fr.alex_app.api.account;

import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.account.AccountDtos.Billing;
import fr.alex_app.api.account.AccountDtos.BillingRequest;
import fr.alex_app.api.backup.auth.BackupPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/**
 * The billing identity of the account, written by the desktop app from its settings (DPoP token for
 * https://api.alex-app.fr/account, filter on /desktop/v1/*): same rules and normalization as the site's
 * PUT /account/billing.
 */
@RestController
@RequestMapping("/desktop/v1")
class DesktopBillingController {

    private final AccountService accounts;

    DesktopBillingController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PutMapping("/billing")
    Billing saveBilling(HttpServletRequest request, @Valid @RequestBody BillingRequest body) {
        return accounts.saveBilling(BackupPrincipal.of(request).userId(), body);
    }
}
