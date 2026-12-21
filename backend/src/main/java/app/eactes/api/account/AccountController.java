package app.eactes.api.account;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import app.eactes.api.account.AccountDtos.Account;
import app.eactes.api.account.AccountDtos.Billing;
import app.eactes.api.account.AccountDtos.BillingRequest;
import app.eactes.api.account.AccountDtos.ChangePasswordRequest;
import app.eactes.api.account.AccountDtos.Message;
import app.eactes.api.account.AccountDtos.PasswordRequest;
import app.eactes.api.account.AccountDtos.TokenRequest;
import app.eactes.api.security.AuthUser;
import app.eactes.api.security.SessionCookies;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/** The logged-in user's own account (openapi.yaml tag Account, and the password change). */
@RestController
@RequestMapping("/account")
class AccountController {

    private final AccountService accounts;
    private final SessionCookies cookies;

    AccountController(AccountService accounts, SessionCookies cookies) {
        this.accounts = accounts;
        this.cookies = cookies;
    }

    @GetMapping
    Account account(@AuthenticationPrincipal AuthUser user) {
        return accounts.account(user.id());
    }

    /** Create or replace the billing profile the invoices are addressed to (site: /compte). */
    @PutMapping("/billing")
    Billing saveBilling(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody BillingRequest body) {
        return accounts.saveBilling(user.id(), body);
    }

    @PutMapping("/password")
    ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthUser user,
            @Valid @RequestBody ChangePasswordRequest body) {
        accounts.changePassword(user.id(), user.sessionId(), body.currentPassword(), body.newPassword());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/deletion")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Message requestDeletion(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody PasswordRequest body) {
        accounts.requestDeletion(user.id(), body.password());
        return new Message("Check your mailbox to confirm the deletion.");
    }

    /** Public on purpose (the link may be opened on another device): the token is the proof. */
    @PostMapping("/deletion/confirm")
    ResponseEntity<Void> confirmDeletion(@Valid @RequestBody TokenRequest body, HttpServletResponse response) {
        accounts.confirmDeletion(body.token());
        cookies.clear(response);
        return ResponseEntity.noContent().build();
    }
}
