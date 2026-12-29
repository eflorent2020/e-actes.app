package fr.alex_app.api.assistance;

import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.assistance.AssistanceRepository.Request;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.security.AuthUser;

/** Remote assistance as the customer sees it (Mon compte → Assistance). */
@RestController
@RequestMapping("/account/assistance")
class AssistanceController {

    record AskBody(String rustdeskId, String reason, boolean consent) {
    }

    /** One request, as its customer sees it. */
    record MyRequest(UUID id, String rustdeskId, String reason, Instant createdAt, Instant expiresAt,
            Instant cancelledAt, Instant startedAt, Instant endedAt) {

        static MyRequest of(Request r) {
            return new MyRequest(r.id(), r.rustdeskId(), r.reason(), r.createdAt(), r.expiresAt(), r.cancelledAt(),
                    r.startedAt(), r.endedAt());
        }
    }

    /**
     * `available`: the server is configured and the client file is there; `host` / `key`: for a manual setup
     * (macOS, Linux); `clientVersion`: the RustDesk version served.
     */
    record Assistance(boolean available, String host, String key, String clientVersion, List<MyRequest> requests) {
    }

    private final AssistanceService assistance;

    AssistanceController(AssistanceService assistance) {
        this.assistance = assistance;
    }

    @GetMapping
    Assistance get(@AuthenticationPrincipal AuthUser user) {
        AssistanceProperties p = assistance.properties();
        boolean on = p.enabled();
        return new Assistance(on && clientPresent(p), on ? p.host() : null, on ? p.key() : null,
                on ? p.clientVersion() : null, assistance.ofUser(user.id()).stream().map(MyRequest::of).toList());
    }

    /** The Windows client, named so that it configures itself for our server. Signed-in customers only. */
    @GetMapping("/client")
    ResponseEntity<Resource> client() {
        AssistanceProperties p = assistance.properties();
        if (!p.enabled() || !clientPresent(p)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ASSISTANCE_DISABLED",
                    "L'assistance à distance n'est pas disponible pour l'instant.");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(p.clientFileName()).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(new FileSystemResource(p.clientFile()));
    }

    @PostMapping
    MyRequest ask(@AuthenticationPrincipal AuthUser user, @RequestBody AskBody body) {
        return MyRequest.of(assistance.ask(user.id(), body.rustdeskId(), body.reason(), body.consent()));
    }

    @PostMapping("/{id}/cancel")
    ResponseEntity<Void> cancel(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        assistance.cancel(user.id(), id);
        return ResponseEntity.noContent().build();
    }

    private static boolean clientPresent(AssistanceProperties p) {
        return p.clientFile() != null && Files.isRegularFile(p.clientFile());
    }
}
