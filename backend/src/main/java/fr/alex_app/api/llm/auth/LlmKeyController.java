package fr.alex_app.api.llm.auth;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.backup.auth.BackupPrincipal;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;

/**
 * API keys of the model router: the account's own (site session, §9.4) and the device's (DPoP token of the desktop
 * app for https://api.alex-app.fr/llm, §19.3). Key values only ever appear in a creation answer (no-store).
 */
@RestController
class LlmKeyController {

    record DeviceConfig(String baseUrl, String defaultModel) {
    }

    private final ApiKeyService keys;
    private final JdbcClient jdbc;
    private final AlexProperties properties;

    LlmKeyController(ApiKeyService keys, JdbcClient jdbc, AlexProperties properties) {
        this.keys = keys;
        this.jdbc = jdbc;
        this.properties = properties;
    }

    // --- the site

    @GetMapping("/account/llm/keys")
    List<ApiKeyRepository.ApiKey> list(@AuthenticationPrincipal AuthUser user) {
        return keys.list(user.id());
    }

    @PostMapping("/account/llm/keys")
    ResponseEntity<ApiKeyService.Created> create(@AuthenticationPrincipal AuthUser user,
            @RequestBody ApiKeyService.PersonalRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(keys.createPersonal(user.id(), user.roles(), body));
    }

    @PatchMapping("/account/llm/keys/{keyId}")
    ApiKeyRepository.ApiKey update(@AuthenticationPrincipal AuthUser user, @PathVariable UUID keyId,
            @RequestBody ApiKeyService.PersonalRequest body) {
        return keys.update(user.id(), keyId, body);
    }

    @DeleteMapping("/account/llm/keys/{keyId}")
    ResponseEntity<Void> revoke(@AuthenticationPrincipal AuthUser user, @PathVariable UUID keyId) {
        keys.revoke(user.id(), keyId, "USER");
        return ResponseEntity.noContent().build();
    }

    // --- the desktop app (BackupAuthFilter on /desktop/llm/v1/*, resource https://api.alex-app.fr/llm)

    @GetMapping("/desktop/llm/v1/config")
    DeviceConfig config(HttpServletRequest request) {
        BackupPrincipal.of(request);
        String base = properties.oauth().issuer().replaceAll("/+$", "");
        return new DeviceConfig(URI.create(base + "/llm/v1").toString(), "auto");
    }

    @GetMapping("/desktop/llm/v1/key")
    ApiKeyService.DeviceStatus deviceStatus(HttpServletRequest request) {
        return keys.deviceStatus(BackupPrincipal.of(request).grantId());
    }

    @PostMapping("/desktop/llm/v1/key")
    ResponseEntity<ApiKeyService.Created> deviceKey(HttpServletRequest request) {
        BackupPrincipal who = BackupPrincipal.of(request);
        List<String> roles = jdbc.sql("SELECT roles FROM app_user WHERE id = :id").param("id", who.userId())
                .query((rs, n) -> fr.alex_app.api.common.Sql.textArray(rs, "roles")).single();
        String device = jdbc.sql("SELECT device_name FROM oauth_grant WHERE id = :g").param("g", who.grantId())
                .query(String.class).optional().orElse(null);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(keys.createOrRotateDevice(who.userId(), roles, who.grantId(), device));
    }

    @DeleteMapping("/desktop/llm/v1/key")
    ResponseEntity<Void> revokeDeviceKey(HttpServletRequest request) {
        keys.revokeDevice(BackupPrincipal.of(request).grantId());
        return ResponseEntity.noContent().build();
    }
}
