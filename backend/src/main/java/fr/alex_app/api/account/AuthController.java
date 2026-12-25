package fr.alex_app.api.account;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.account.AccountDtos.Account;
import fr.alex_app.api.account.AccountDtos.EmailRequest;
import fr.alex_app.api.account.AccountDtos.LoginRequest;
import fr.alex_app.api.account.AccountDtos.Message;
import fr.alex_app.api.account.AccountDtos.RegisterRequest;
import fr.alex_app.api.account.AccountDtos.ResetPasswordRequest;
import fr.alex_app.api.account.AccountDtos.TokenRequest;
import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.SessionCookies;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/** Registration, session and lost password (openapi.yaml tags Registration, Session, Password). */
@RestController
@RequestMapping("/auth")
class AuthController {

    private static final Message ACCEPTED = new Message("If the address can receive it, an email is on its way.");

    private final AccountService accounts;
    private final SessionCookies cookies;

    AuthController(AccountService accounts, SessionCookies cookies) {
        this.accounts = accounts;
        this.cookies = cookies;
    }

    /** Sets the XSRF-TOKEN cookie (every response does; this one exists so the site can ask for it first). */
    @GetMapping("/csrf")
    ResponseEntity<Void> csrf() {
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Message register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request) {
        accounts.register(body.email(), body.password(), body.locale(), request.getRemoteAddr());
        return ACCEPTED;
    }

    @PostMapping("/verify-email")
    Account verifyEmail(@Valid @RequestBody TokenRequest body, HttpServletRequest request,
            HttpServletResponse response) {
        AccountService.LoggedIn in = accounts.verifyEmail(body.token(), request.getHeader(HttpHeaders.USER_AGENT));
        cookies.set(response, in.sessionToken());
        return in.account();
    }

    @PostMapping("/verify-email/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Message resend(@Valid @RequestBody EmailRequest body, HttpServletRequest request) {
        accounts.resendVerification(body.email(), request.getRemoteAddr());
        return ACCEPTED;
    }

    @PostMapping("/login")
    Account login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        AccountService.LoggedIn in = accounts.login(body.email(), body.password(), request.getRemoteAddr(),
                request.getHeader(HttpHeaders.USER_AGENT));
        cookies.set(response, in.sessionToken());
        return in.account();
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@AuthenticationPrincipal AuthUser user, HttpServletResponse response) {
        accounts.logout(user.sessionId());
        cookies.clear(response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Message forgot(@Valid @RequestBody EmailRequest body, HttpServletRequest request) {
        accounts.forgotPassword(body.email(), request.getRemoteAddr());
        return ACCEPTED;
    }

    @PostMapping("/password/reset")
    ResponseEntity<Void> reset(@Valid @RequestBody ResetPasswordRequest body) {
        accounts.resetPassword(body.token(), body.newPassword());
        return ResponseEntity.noContent().build();
    }
}
