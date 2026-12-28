package fr.alex_app.api.account;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.security.AuthUser;

/**
 * The account's sessions on the site (SPEC-10-espace-client.md §9, besoin B8 de SPEC-00-socle.md): which browsers
 * are signed in, and « sign out everywhere ». The current session ends through POST /auth/logout, not here.
 */
@RestController
@RequestMapping("/account/sessions")
class SessionController {

    /** `userAgent` as the browser sent it (the site turns it into « Firefox · Windows »). */
    record SessionView(long id, String userAgent, Instant createdAt, Instant lastSeenAt, boolean current) {
    }

    private final SessionRepository sessions;
    private final Clock clock;

    SessionController(SessionRepository sessions, Clock clock) {
        this.sessions = sessions;
        this.clock = clock;
    }

    @GetMapping
    List<SessionView> list(@AuthenticationPrincipal AuthUser user) {
        return sessions.listForUser(user.id(), clock.instant()).stream()
                .map(s -> new SessionView(s.id(), s.userAgent(), s.createdAt(), s.lastSeenAt(),
                        s.id() == user.sessionId()))
                .toList();
    }

    @DeleteMapping("/{sessionId}")
    ResponseEntity<Void> end(@AuthenticationPrincipal AuthUser user, @PathVariable long sessionId) {
        if (sessionId == user.sessionId()) {
            throw ApiException.validation("sessionId", "CURRENT_SESSION", "Use POST /auth/logout for this session.");
        }
        if (!sessions.deleteForUser(user.id(), sessionId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such session.");
        }
        return ResponseEntity.noContent().build();
    }

    /** Every other session of the account: the one asking stays signed in. */
    @DeleteMapping
    ResponseEntity<Void> endOthers(@AuthenticationPrincipal AuthUser user) {
        sessions.deleteAllForUser(user.id(), user.sessionId());
        return ResponseEntity.noContent().build();
    }
}
