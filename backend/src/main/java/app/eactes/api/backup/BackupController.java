package app.eactes.api.backup;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import app.eactes.api.backup.BackupDtos.Changes;
import app.eactes.api.backup.BackupDtos.CommitRequest;
import app.eactes.api.backup.BackupDtos.CommitResponse;
import app.eactes.api.backup.BackupDtos.CreateVaultRequest;
import app.eactes.api.backup.BackupDtos.DeviceStatus;
import app.eactes.api.backup.BackupDtos.DownloadRequest;
import app.eactes.api.backup.BackupDtos.DownloadResponse;
import app.eactes.api.backup.BackupDtos.PrepareRequest;
import app.eactes.api.backup.BackupDtos.PrepareResponse;
import app.eactes.api.backup.BackupDtos.Head;
import app.eactes.api.backup.BackupDtos.Keyring;
import app.eactes.api.backup.BackupDtos.PutDeviceRequest;
import app.eactes.api.backup.BackupDtos.Usage;
import app.eactes.api.backup.BackupDtos.Vault;
import app.eactes.api.backup.auth.BackupPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * The backup service of the desktop app (BACKUP-SPEC.md §5), phase 2: the mirror, its keyring, usage. Every route
 * is behind the backup access check (DPoP token for https://api.e-actes.app/backup, live device, plugin version).
 */
@RestController
@Validated
@RequestMapping("/backup/v1")
class BackupController {

    private final VaultService vaults;
    private final ObjectService objects;
    private final CommitService commits;

    BackupController(VaultService vaults, ObjectService objects, CommitService commits) {
        this.vaults = vaults;
        this.objects = objects;
        this.commits = commits;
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

    @PostMapping("/objects:prepare")
    PrepareResponse prepare(HttpServletRequest request, @Valid @RequestBody PrepareRequest body) {
        return objects.prepare(BackupPrincipal.of(request), request.getHeader(Mirror.VAULT_HEADER),
                request.getHeader(Mirror.EPOCH_HEADER), body);
    }

    @PostMapping("/objects/{objectId}:complete")
    Usage complete(HttpServletRequest request, @PathVariable String objectId) {
        return objects.complete(BackupPrincipal.of(request), objectId);
    }

    @PostMapping("/objects:download")
    DownloadResponse download(HttpServletRequest request, @Valid @RequestBody DownloadRequest body) {
        return objects.download(BackupPrincipal.of(request), body);
    }

    @PostMapping("/files:commit")
    CommitResponse commit(HttpServletRequest request, @Valid @RequestBody CommitRequest body) {
        return commits.commit(BackupPrincipal.of(request), request.getHeader(Mirror.VAULT_HEADER),
                request.getHeader(Mirror.EPOCH_HEADER), body);
    }

    @GetMapping("/changes")
    Changes changes(HttpServletRequest request, @RequestParam(defaultValue = "0") @Min(0) long since,
            @RequestParam(defaultValue = "1000") @Min(1) @Max(1000) int limit) {
        return commits.changes(BackupPrincipal.of(request), since, limit);
    }

    @PutMapping("/devices/self/status")
    ResponseEntity<Void> status(HttpServletRequest request, @Valid @RequestBody DeviceStatus body) {
        vaults.deviceStatus(BackupPrincipal.of(request), body);
        return ResponseEntity.noContent().build();
    }

    /** 409 REVISION_CONFLICT with the current state of each entry in conflict (the device merges, then retries). */
    @ExceptionHandler(CommitService.RevisionConflict.class)
    ResponseEntity<ProblemDetail> conflict(CommitService.RevisionConflict e) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "An entry changed on another device: merge, then retry.");
        p.setProperty("code", "REVISION_CONFLICT");
        p.setProperty("conflicts", e.conflicts());
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
}
