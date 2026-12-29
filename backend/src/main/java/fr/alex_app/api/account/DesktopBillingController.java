package fr.alex_app.api.account;

import org.springframework.web.bind.annotation.GetMapping;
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
 * The billing identity of the account, read by the desktop app (a new vault is provisioned from it: the default
 * lawyer's note) and written from its settings (DPoP token for https://api.alex-app.fr/account, filter on
 * /desktop/v1/*): same rules and normalization as the site's PUT /account/billing.
 */
@RestController
@RequestMapping("/desktop/v1")
class DesktopBillingController {

    private final AccountService accounts;

    DesktopBillingController(AccountService accounts) {
        this.accounts = accounts;
    }

    /** What the desktop app provisions a new vault with: the account's email and billing identity (null if none). */
    record DesktopAccount(String email, Billing billing) {
    }

    @GetMapping("/account")
    DesktopAccount account(HttpServletRequest request) {
        AccountDtos.Account a = accounts.account(BackupPrincipal.of(request).userId());
        return new DesktopAccount(a.email(), a.billing());
    }

    @PutMapping("/billing")
    Billing saveBilling(HttpServletRequest request, @Valid @RequestBody BillingRequest body) {
        return accounts.saveBilling(BackupPrincipal.of(request).userId(), body);
    }
}
