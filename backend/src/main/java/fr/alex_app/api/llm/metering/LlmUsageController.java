package fr.alex_app.api.llm.metering;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.Sql;
import fr.alex_app.api.llm.auth.ApiKeyRepository;
import fr.alex_app.api.llm.auth.ApiKeyService;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;
import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.otp.SensitiveAdminAction;

/** Consumption for the account (site) and the admins (§9.4, §10, §21). */
@RestController
class LlmUsageController {

    record AlertsRequest(Boolean optOut) {
    }

    record LimitsRequest(Long monthlyBudgetMicroEur, Integer requestsPerMinute, Integer concurrentStreams,
            Boolean euOnly, Boolean suspended, String note) {
    }

    record AlertTest(String template, String locale) {
    }

    private final LlmUsageService usage;
    private final fr.alex_app.api.llm.policy.PolicyResolver policies;
    private final ApiKeyService keys;
    private final JdbcClient jdbc;
    private final AdminEvents events;
    private final Outbox outbox;
    private final Clock clock;

    LlmUsageController(LlmUsageService usage, fr.alex_app.api.llm.policy.PolicyResolver policies, ApiKeyService keys,
            JdbcClient jdbc, AdminEvents events, Outbox outbox, Clock clock) {
        this.usage = usage;
        this.policies = policies;
        this.keys = keys;
        this.jdbc = jdbc;
        this.events = events;
        this.outbox = outbox;
        this.clock = clock;
    }

    // --- the account

    @GetMapping("/account/llm/usage")
    Map<String, Object> mine(@AuthenticationPrincipal AuthUser user) {
        Map<String, Object> out = new java.util.LinkedHashMap<>(usage.history(user.id()));
        // The plan's thresholds (80, 100…): the site shows them next to the « not before 100 % » switch.
        out.put("alert_thresholds", policies.resolve(user.id()).map(p -> p.plan().alertThresholds()).orElse(List.of()));
        return out;
    }

    @GetMapping("/account/llm/requests")
    List<Map<String, Object>> requests(@AuthenticationPrincipal AuthUser user,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Instant before, @RequestParam(defaultValue = "100") int limit) {
        return usage.requests(user.id(), from, to, before, limit);
    }

    @GetMapping(value = "/account/llm/usage.csv", produces = "text/csv")
    ResponseEntity<String> csv(@AuthenticationPrincipal AuthUser user, @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"consommation-ia.csv\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8")).body(usage.requestsCsv(user.id(), from, to));
    }

    @PutMapping("/account/llm/alerts")
    ResponseEntity<Void> alerts(@AuthenticationPrincipal AuthUser user, @RequestBody AlertsRequest body) {
        usage.setAlertsOptOut(user.id(), Boolean.TRUE.equals(body.optOut()));
        return ResponseEntity.noContent().build();
    }

    // --- the admins

    @GetMapping("/admin/llm/usage")
    List<Map<String, Object>> aggregate(@RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to, @RequestParam(required = false) String groupBy) {
        return usage.aggregate(from(from), to(to), groupBy);
    }

    @GetMapping(value = "/admin/llm/usage.csv", produces = "text/csv")
    ResponseEntity<String> aggregateCsv(@RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to, @RequestParam(required = false) String groupBy) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"usage-ia.csv\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(usage.aggregateCsv(from(from), to(to), groupBy));
    }

    @GetMapping("/admin/llm/dashboard")
    Map<String, Object> dashboard() {
        return usage.dashboard();
    }

    @GetMapping("/admin/users/{userId}/llm-usage")
    Map<String, Object> userUsage(@PathVariable UUID userId) {
        Map<String, Object> out = new java.util.LinkedHashMap<>(usage.history(userId));
        out.put("requests", usage.requests(userId, null, null, null, 100));
        return out;
    }

    @GetMapping("/admin/users/{userId}/llm-limits")
    Map<String, Object> limits(@PathVariable UUID userId) {
        return jdbc.sql("SELECT * FROM llm_user_limit WHERE user_id = :u").param("u", userId).query().listOfRows()
                .stream().findFirst().orElse(Map.of());
    }

    @PutMapping("/admin/users/{userId}/llm-limits")
    @SensitiveAdminAction("change the AI limits of an account")
    Map<String, Object> setLimits(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId,
            @RequestBody LimitsRequest r) {
        if ((r.monthlyBudgetMicroEur() != null && r.monthlyBudgetMicroEur() < 0)
                || (r.requestsPerMinute() != null && r.requestsPerMinute() < 1)
                || (r.concurrentStreams() != null && r.concurrentStreams() < 1)) {
            throw fr.alex_app.api.common.ApiException.validation("limits", "OUT_OF_BOUNDS", "Positive limits.");
        }
        jdbc.sql("""
                INSERT INTO llm_user_limit (user_id, monthly_budget_micro_eur, requests_per_minute, concurrent_streams,
                    eu_only, suspended, note, updated_at)
                VALUES (:u, :b, :rpm, :s, :eu, :susp, :note, :now)
                ON CONFLICT (user_id) DO UPDATE SET monthly_budget_micro_eur = :b, requests_per_minute = :rpm,
                    concurrent_streams = :s, eu_only = :eu, suspended = :susp, note = :note, updated_at = :now""")
                .param("u", userId).param("b", r.monthlyBudgetMicroEur()).param("rpm", r.requestsPerMinute())
                .param("s", r.concurrentStreams()).param("eu", r.euOnly()).param("susp", Boolean.TRUE.equals(r.suspended()))
                .param("note", r.note()).param("now", Sql.ts(clock.instant())).update();
        fr.alex_app.api.llm.auth.LlmKeyFilter.evictAll();
        events.record(admin.id(), "user:" + userId, "LLM_LIMITS_SET",
                Map.of("monthlyBudgetMicroEur", String.valueOf(r.monthlyBudgetMicroEur()),
                        "suspended", String.valueOf(r.suspended())), clock.instant());
        return limits(userId);
    }

    @DeleteMapping("/admin/users/{userId}/llm-limits")
    @SensitiveAdminAction("remove the AI limits of an account")
    ResponseEntity<Void> clearLimits(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId) {
        jdbc.sql("DELETE FROM llm_user_limit WHERE user_id = :u").param("u", userId).update();
        fr.alex_app.api.llm.auth.LlmKeyFilter.evictAll();
        events.record(admin.id(), "user:" + userId, "LLM_LIMITS_CLEARED", Map.of(), clock.instant());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/admin/users/{userId}/llm-keys")
    List<ApiKeyRepository.ApiKey> userKeys(@PathVariable UUID userId) {
        return keys.list(userId);
    }

    @DeleteMapping("/admin/users/{userId}/llm-keys/{keyId}")
    ResponseEntity<Void> revokeUserKey(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId,
            @PathVariable UUID keyId) {
        keys.revoke(userId, keyId, "ADMIN");
        events.record(admin.id(), "user:" + userId, "LLM_KEY_REVOKED", Map.of("key", keyId.toString()), clock.instant());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/admin/llm/alerts")
    List<Map<String, Object>> sentAlerts(@RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        return usage.alerts(from(from), to(to));
    }

    /** Sends every consumption template (or one) to the admin, to check how they read. */
    @PostMapping("/admin/llm/alerts/test")
    ResponseEntity<Void> testAlerts(@AuthenticationPrincipal AuthUser admin, @RequestBody(required = false) AlertTest body) {
        String locale = body == null || body.locale() == null ? "fr" : body.locale();
        List<Template> templates = List.of(Template.LLM_BUDGET_THRESHOLD, Template.LLM_BUDGET_REACHED,
                Template.LLM_ADMIN_SPEND, Template.LLM_ADMIN_ROUTE_DOWN, Template.LLM_ADMIN_NO_ROUTE,
                Template.LLM_ADMIN_PROVIDER_KEY_REJECTED, Template.LLM_KEY_CREATED, Template.LLM_OFFER_GRANTED,
                Template.LLM_ACCESS_ENDED);
        for (Template t : templates) {
            if (body != null && body.template() != null && !t.name().equals(body.template())) {
                continue;
            }
            outbox.enqueue(admin.id(), admin.email(), t, locale, Map.of("percent", "80", "used", "16,00",
                    "budget", "20,00", "amount", "100,00", "route", "exemple", "key", "exemple / principale",
                    "name", "exemple", "prefix", "alx_Exem", "until", "2027-06-30"), clock.instant());
        }
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/admin/events")
    List<Map<String, Object>> adminEvents(@RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to, @RequestParam(required = false) String target) {
        return usage.events(from(from), to(to), target);
    }

    private Instant from(Instant v) {
        return v != null ? v : clock.instant().minus(Duration.ofDays(31));
    }

    private Instant to(Instant v) {
        return v != null ? v : clock.instant().plus(Duration.ofMinutes(1));
    }
}
