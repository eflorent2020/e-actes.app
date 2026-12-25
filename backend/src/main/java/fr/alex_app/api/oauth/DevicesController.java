package fr.alex_app.api.oauth;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;

/** The desktop apps connected to the logged-in account (openapi.yaml Device). */
@RestController
@RequestMapping("/account/devices")
class DevicesController {

    record Device(UUID id, String name, List<String> resources, Instant createdAt, Instant lastUsedAt,
            Instant expiresAt, Instant revokedAt) {
    }

    private final OAuthService oauth;

    DevicesController(OAuthService oauth) {
        this.oauth = oauth;
    }

    @GetMapping
    List<Device> list(@AuthenticationPrincipal AuthUser user) {
        return oauth.devices(user.id()).stream()
                .map(g -> new Device(g.id(), g.deviceName(), g.resources(), g.createdAt(), g.lastUsedAt(),
                        g.expiresAt(), g.revokedAt()))
                .toList();
    }

    @DeleteMapping("/{deviceId}")
    ResponseEntity<Void> revoke(@AuthenticationPrincipal AuthUser user, @PathVariable UUID deviceId,
            @RequestParam(defaultValue = "false") boolean wipe) {
        oauth.revokeDevice(user.id(), deviceId, wipe);
        return ResponseEntity.noContent().build();
    }
}
