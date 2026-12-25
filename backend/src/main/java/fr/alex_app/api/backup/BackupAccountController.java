package fr.alex_app.api.backup;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.backup.BackupDtos.AccountBackup;
import fr.alex_app.api.security.AuthUser;

/**
 * The backup on the account page (site session, plugin's BACKUP-SPEC.md §5 and §7.6): what waits for the lawyer,
 * and the confirmations a compromised device cannot give itself.
 */
@RestController
@RequestMapping("/account/backup")
class BackupAccountController {

    private final ConfirmationService confirmations;

    BackupAccountController(ConfirmationService confirmations) {
        this.confirmations = confirmations;
    }

    @GetMapping
    AccountBackup backup(@AuthenticationPrincipal AuthUser user) {
        return confirmations.account(user.id());
    }

    @PostMapping("/confirmations/{id}")
    ResponseEntity<Void> confirm(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        confirmations.confirm(user.id(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/confirmations/{id}:cancel")
    ResponseEntity<Void> cancel(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        confirmations.cancel(user.id(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/quarantine/{n}:confirm")
    ResponseEntity<Void> confirmQuarantine(@AuthenticationPrincipal AuthUser user, @PathVariable long n) {
        confirmations.decideQuarantine(user.id(), n, false);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/quarantine/{n}:restore")
    ResponseEntity<Void> restoreQuarantine(@AuthenticationPrincipal AuthUser user, @PathVariable long n) {
        confirmations.decideQuarantine(user.id(), n, true);
        return ResponseEntity.noContent().build();
    }
}
