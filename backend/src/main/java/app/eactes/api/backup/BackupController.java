package app.eactes.api.backup;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import app.eactes.api.backup.BackupDtos.CreateVaultRequest;
import app.eactes.api.backup.BackupDtos.Head;
import app.eactes.api.backup.BackupDtos.Keyring;
import app.eactes.api.backup.BackupDtos.PutDeviceRequest;
import app.eactes.api.backup.BackupDtos.Usage;
import app.eactes.api.backup.BackupDtos.Vault;
import app.eactes.api.backup.auth.BackupPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/**
 * The backup service of the desktop app (BACKUP-SPEC.md §5), phase 2: the mirror, its keyring, usage. Every route
 * is behind the backup access check (DPoP token for https://api.e-actes.app/backup, live device, plugin version).
 */
@RestController
@RequestMapping("/backup/v1")
class BackupController {

    private final VaultService vaults;

    BackupController(VaultService vaults) {
        this.vaults = vaults;
    }

    @GetMapping("/head")
    Head head(HttpServletRequest request) {
        return vaults.head(BackupPrincipal.of(request));
    }

    @GetMapping("/vault")
    Vault vault(HttpServletRequest request) {
        return vaults.vault(BackupPrincipal.of(request));
    }

    @PutMapping("/vault")
    Vault create(HttpServletRequest request, @Valid @RequestBody CreateVaultRequest body) {
        return vaults.create(BackupPrincipal.of(request), body);
    }

    @GetMapping("/keyring")
    Keyring keyring(HttpServletRequest request, @RequestParam(required = false) Long epoch) {
        return vaults.keyring(BackupPrincipal.of(request), epoch);
    }

    @PutMapping("/keyring/{epoch}/devices/{grantId}")
    Keyring putDevice(HttpServletRequest request, @PathVariable long epoch, @PathVariable UUID grantId,
            @Valid @RequestBody PutDeviceRequest body) {
        return vaults.putDevice(BackupPrincipal.of(request), epoch, grantId, body);
    }

    @GetMapping("/usage")
    Usage usage(HttpServletRequest request) {
        return vaults.usage(BackupPrincipal.of(request));
    }
}
