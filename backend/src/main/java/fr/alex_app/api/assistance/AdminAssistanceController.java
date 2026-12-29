package fr.alex_app.api.assistance;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.assistance.AssistanceRepository.Request;
import fr.alex_app.api.security.AuthUser;

/** Remote assistance in the console, role ADMIN (SecurityConfig, /admin/**): the requests and the connect link. */
@RestController
@RequestMapping("/admin/assistance")
class AdminAssistanceController {

    /** `open`: waiting for an administrator; `link`: opens RustDesk connected to the customer. */
    record AdminRequest(UUID id, String email, String company, String rustdeskId, String reason, Instant createdAt,
            Instant expiresAt, Instant cancelledAt, Instant startedAt, String startedBy, Instant endedAt, boolean open,
            String link) {

        static AdminRequest of(Request r, Instant now) {
            return new AdminRequest(r.id(), r.email(), r.company(), r.rustdeskId(), r.reason(), r.createdAt(),
                    r.expiresAt(), r.cancelledAt(), r.startedAt(), r.startedBy(), r.endedAt(), r.open(now),
                    AssistanceService.connectLink(r.rustdeskId()));
        }
    }

    private final AssistanceService assistance;
    private final Clock clock;

    AdminAssistanceController(AssistanceService assistance, Clock clock) {
        this.assistance = assistance;
        this.clock = clock;
    }

    @GetMapping
    List<AdminRequest> list() {
        Instant now = clock.instant();
        return assistance.recent().stream().map(r -> AdminRequest.of(r, now)).toList();
    }

    @PostMapping("/{id}/start")
    AdminRequest start(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID id) {
        return AdminRequest.of(assistance.start(admin.id(), id), clock.instant());
    }

    @PostMapping("/{id}/end")
    AdminRequest end(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID id) {
        return AdminRequest.of(assistance.end(admin.id(), id), clock.instant());
    }
}
