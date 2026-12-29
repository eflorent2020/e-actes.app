package fr.alex_app.api.assistance;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.assistance.AssistanceRepository.Request;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.RateLimiter;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * Remote assistance: the customer asks (RustDesk ID, reason, consent), the administrators are emailed, one of them
 * connects from the console (link `rustdesk://connection/new/<id>`) and closes the session. Starting and ending are
 * written to the administration log: the trace of every look at a customer's screen.
 */
@Service
public class AssistanceService {

    /** RustDesk IDs are shown with spaces (« 123 456 789 »); custom IDs are letters, digits, `_` and `-`. */
    static String normalizeId(String raw) {
        String id = raw == null ? "" : raw.replaceAll("\\s+", "");
        if (!id.matches("[A-Za-z0-9_-]{6,16}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ASSISTANCE_ID_INVALID",
                    "L'identifiant affiché par l'assistance compte de 6 à 16 chiffres ou lettres.");
        }
        return id;
    }

    /** The link that opens RustDesk on the administrator's computer, connected to the customer's ID. */
    static String connectLink(String rustdeskId) {
        return "rustdesk://connection/new/" + rustdeskId;
    }

    private final AssistanceRepository requests;
    private final AssistanceProperties properties;
    private final AdminEvents adminEvents;
    private final RateLimiter limiter;
    private final AlexProperties alex;
    private final Clock clock;

    AssistanceService(AssistanceRepository requests, AssistanceProperties properties, AdminEvents adminEvents,
            RateLimiter limiter, AlexProperties alex, Clock clock) {
        this.requests = requests;
        this.properties = properties;
        this.adminEvents = adminEvents;
        this.limiter = limiter;
        this.alex = alex;
        this.clock = clock;
    }

    AssistanceProperties properties() {
        return properties;
    }

    List<Request> ofUser(UUID userId) {
        return requests.ofUser(userId, 10);
    }

    @Transactional
    Request ask(UUID userId, String rawId, String reason, boolean consent) {
        requireEnabled();
        if (!consent) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ASSISTANCE_CONSENT_REQUIRED",
                    "Cochez l'autorisation de voir votre écran pendant la session.");
        }
        String text = reason == null ? "" : reason.strip();
        if (text.isEmpty() || text.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ASSISTANCE_REASON_INVALID",
                    "Décrivez le problème en quelques mots (500 caractères au plus).");
        }
        limiter.check("assistance:user:" + userId, 5, Duration.ofHours(1));
        Instant now = clock.instant();
        Request r = requests.create(userId, normalizeId(rawId), text, now, now.plus(properties.requestTtl()));
        adminEvents.emailAdmins(Template.ASSISTANCE_REQUESTED, Map.of(
                "email", r.email(),
                "company", r.company() == null ? "—" : r.company(),
                "reason", r.reason(),
                "link", alex.publicUrl().resolve("/admin/assistance").toString()), now);
        return r;
    }

    void cancel(UUID userId, UUID id) {
        if (!requests.cancel(id, userId, clock.instant())) {
            throw notFound();
        }
    }

    List<Request> recent() {
        return requests.recent(50);
    }

    @Transactional
    Request start(UUID adminId, UUID id) {
        Instant now = clock.instant();
        if (!requests.start(id, adminId, now)) {
            throw new ApiException(HttpStatus.CONFLICT, "ASSISTANCE_NOT_OPEN",
                    "Cette demande n'attend plus : annulée, expirée ou déjà prise.");
        }
        Request r = requests.find(id).orElseThrow();
        adminEvents.record(adminId, "user:" + r.userId(), "assistance.start",
                Map.of("request", id.toString(), "rustdeskId", r.rustdeskId()), now);
        return r;
    }

    @Transactional
    Request end(UUID adminId, UUID id) {
        Instant now = clock.instant();
        if (!requests.end(id, now)) {
            throw notFound();
        }
        Request r = requests.find(id).orElseThrow();
        adminEvents.record(adminId, "user:" + r.userId(), "assistance.end", Map.of("request", id.toString()), now);
        return r;
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ASSISTANCE_DISABLED",
                    "L'assistance à distance n'est pas disponible pour l'instant.");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such assistance request.");
    }
}
