package fr.alex_app.api.backup;

import fr.alex_app.api.backup.BackupDtos.LabelRequest;
import fr.alex_app.api.backup.BackupDtos.DeviceEvent;
import fr.alex_app.api.oauth.OAuthService;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.backup.BackupDtos.RotateRequest;
import fr.alex_app.api.backup.BackupDtos.RevokeRequest;
import fr.alex_app.api.backup.BackupDtos.BackupDevice;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.backup.BackupDtos.Changes;
import fr.alex_app.api.backup.BackupDtos.Confirmation;
import fr.alex_app.api.backup.BackupDtos.QuarantineDone;
import fr.alex_app.api.backup.BackupDtos.QuarantineState;
import fr.alex_app.api.backup.BackupDtos.CommitRequest;
import fr.alex_app.api.backup.BackupDtos.CommitResponse;
import fr.alex_app.api.backup.BackupDtos.CreateVaultRequest;
import fr.alex_app.api.backup.BackupDtos.DeviceStatus;
import fr.alex_app.api.backup.BackupDtos.DownloadRequest;
import fr.alex_app.api.backup.BackupDtos.DownloadResponse;
import fr.alex_app.api.backup.BackupDtos.PrepareRequest;
import fr.alex_app.api.backup.BackupDtos.PrepareResponse;
import fr.alex_app.api.backup.BackupDtos.Head;
import fr.alex_app.api.backup.BackupDtos.Keyring;
import fr.alex_app.api.backup.BackupDtos.PutDeviceRequest;
import fr.alex_app.api.backup.BackupDtos.Usage;
import fr.alex_app.api.backup.BackupDtos.Vault;
import fr.alex_app.api.backup.auth.BackupPrincipal;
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
    private final PairingService pairings;

    private final ConfirmationService confirmations;
    private final OAuthService oauth;

    BackupController(VaultService vaults, ObjectService objects, CommitService commits, PairingService pairings,
            ConfirmationService confirmations, OAuthService oauth) {
        this.oauth = oauth;
        this.confirmations = confirmations;
        this.vaults = vaults;
        this.objects = objects;
        this.commits = commits;
        this.pairings = pairings;
    }

    @PostMapping("/events")
    ResponseEntity<Void> event(HttpServletRequest request, @Valid @RequestBody DeviceEvent body) {
        vaults.reported(BackupPrincipal.of(request), body);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/vault/label")
    ResponseEntity<Void> label(HttpServletRequest request, @RequestBody LabelRequest body) {
        vaults.label(BackupPrincipal.of(request), body.displayLabel());
        return ResponseEntity.noContent().build();
    }

    // ---------------------------------------------------------------- devices, revocation, rotation (§7.7)

    @GetMapping("/devices")
    List<BackupDevice> devices(HttpServletRequest request) {
        return vaults.devices(BackupPrincipal.of(request));
    }

    /** Revoke another device of the account (lost, stolen): immediate; a rotation follows. */
    @PostMapping("/devices/{grantId}:revoke")
    ResponseEntity<Void> revoke(HttpServletRequest request, @PathVariable UUID grantId, @RequestBody(required = false) RevokeRequest body) {
        BackupPrincipal who = BackupPrincipal.of(request);
        if (grantId.equals(who.grantId())) {
            throw new ApiException(HttpStatus.CONFLICT, "SELF_REVOKE", "A device cannot revoke itself: sign out instead.");
        }
        oauth.revokeDevice(who.userId(), grantId, body != null && body.wipe());
        return ResponseEntity.noContent().build();
    }

    /** A new epoch after a revocation: the new key wrapped for the recovery key and the remaining devices. */
    @PutMapping("/keyring/{epoch}")
    Keyring rotate(HttpServletRequest request, @PathVariable long epoch, @Valid @RequestBody RotateRequest body) {
        return vaults.rotate(BackupPrincipal.of(request), epoch, body);
    }

    /** A revoked device asked to wipe its vault reports it did (the only call a revoked device may make). */
    @PostMapping("/devices/self:wiped")
    ResponseEntity<Void> wiped(HttpServletRequest request) {
        vaults.wiped(BackupPrincipal.of(request));
        return ResponseEntity.noContent().build();
    }

    // ---------------------------------------------------------------- pairing (BACKUP-CRYPTO.md §8.2)

    @PostMapping("/pairing")
    PairingService.Pairing pairingRequest(HttpServletRequest request, @RequestBody PairingService.PairingRequest body) {
        return pairings.request(BackupPrincipal.of(request), body);
    }

    @GetMapping("/pairing")
    java.util.List<PairingService.Pairing> pairingOpen(HttpServletRequest request) {
        return pairings.open(BackupPrincipal.of(request));
    }

    @GetMapping("/pairing/{requestId}")
    PairingService.Pairing pairingGet(HttpServletRequest request, @PathVariable UUID requestId) {
        return pairings.get(BackupPrincipal.of(request), requestId);
    }

    @PostMapping("/pairing/{requestId}:accept")
    PairingService.Pairing pairingAccept(HttpServletRequest request, @PathVariable UUID requestId) {
        return pairings.accept(BackupPrincipal.of(request), requestId);
    }

    @PostMapping("/pairing/{requestId}:refuse")
    PairingService.Pairing pairingRefuse(HttpServletRequest request, @PathVariable UUID requestId) {
        return pairings.refuse(BackupPrincipal.of(request), requestId);
    }

    @PutMapping("/pairing/{requestId}/tag")
    PairingService.Pairing pairingTag(HttpServletRequest request, @PathVariable UUID requestId,
            @RequestBody PairingService.TagRequest body) {
        return pairings.tag(BackupPrincipal.of(request), requestId, body);
    }

    @PostMapping("/pairing/{requestId}:approve")
    Keyring pairingApprove(HttpServletRequest request, @PathVariable UUID requestId,
            @RequestBody PairingService.ApproveRequest body) {
        return pairings.approve(BackupPrincipal.of(request), requestId, body);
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

    /** Replace the mirror: executed once confirmed on the site (202 with the request to follow). */
    @PostMapping("/vault:replace")
    ResponseEntity<Confirmation> replace(HttpServletRequest request, @Valid @RequestBody CreateVaultRequest body) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(confirmations.askReplace(BackupPrincipal.of(request), body));
    }

    /** Delete the mirror: executed once confirmed on the site. */
    @DeleteMapping("/vault")
    ResponseEntity<Confirmation> delete(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(confirmations.askDelete(BackupPrincipal.of(request)));
    }

    @GetMapping("/confirmations/{id}")
    Confirmation confirmation(HttpServletRequest request, @PathVariable UUID id) {
        return confirmations.status(BackupPrincipal.of(request), id);
    }

    /** The quarantined mass destruction, if any (204 otherwise), with the previous state of each entry. */
    @GetMapping("/quarantine")
    ResponseEntity<QuarantineState> quarantine(HttpServletRequest request) {
        QuarantineState q = confirmations.quarantine(BackupPrincipal.of(request));
        return q == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(q);
    }

    /** The device re-committed the previous state asked from the site. */
    @PostMapping("/quarantine:restored")
    ResponseEntity<Void> restored(HttpServletRequest request, @Valid @RequestBody QuarantineDone body) {
        confirmations.restored(BackupPrincipal.of(request), body.n());
        return ResponseEntity.noContent().build();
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

    /** Confirms many uploads at once (up to 500). */
    @PostMapping("/objects:complete")
    Usage completeAll(HttpServletRequest request, @Valid @RequestBody BackupDtos.CompleteRequest body) {
        return objects.completeAll(BackupPrincipal.of(request), body.objectIds());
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
