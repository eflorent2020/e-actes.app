package fr.alex_app.api.llm.routing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.llm.LlmSettings;

/**
 * Circuit breaker of routes and provider keys, in memory (one instance; a restart sets everything back to OK):
 * `threshold` consecutive failures → quarantine, doubled at each new failure up to `max`; once it expires, the next
 * request tries again. A key the provider refused (401/403) gets the long quarantine at once (§5.5, §5.6).
 */
@Component
public class RouteHealth {

    public record State(int consecutiveFailures, Instant quarantinedUntil, Duration lastQuarantine, String lastError,
            Instant lastErrorAt, Instant lastSuccessAt) {

        public boolean quarantinedAt(Instant now) {
            return quarantinedUntil != null && quarantinedUntil.isAfter(now);
        }
    }

    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final AppSettings settings;
    private final Clock clock;

    public RouteHealth(AppSettings settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    public static String route(UUID modelId) {
        return "route:" + modelId;
    }

    public static String key(UUID keyId) {
        return "key:" + keyId;
    }

    public boolean quarantined(String id) {
        State s = states.get(id);
        return s != null && s.quarantinedAt(clock.instant());
    }

    public void success(String id) {
        states.put(id, new State(0, null, null, null, null, clock.instant()));
    }

    /** One failure; returns true when this failure starts a quarantine (for the admin alert). */
    public boolean failure(String id, String error) {
        Instant now = clock.instant();
        State old = states.getOrDefault(id, new State(0, null, null, null, null, null));
        int failures = old.consecutiveFailures() + 1;
        long threshold = settings.number(LlmSettings.QUARANTINE_THRESHOLD);
        if (failures < threshold) {
            states.put(id, new State(failures, old.quarantinedUntil(), old.lastQuarantine(), error, now,
                    old.lastSuccessAt()));
            return false;
        }
        Duration next = old.lastQuarantine() == null ? settings.duration(LlmSettings.QUARANTINE_INITIAL)
                : min(old.lastQuarantine().multipliedBy(2), settings.duration(LlmSettings.QUARANTINE_MAX));
        states.put(id, new State(failures, now.plus(next), next, error, now, old.lastSuccessAt()));
        return !old.quarantinedAt(now);
    }

    /** A provider refused this key: long quarantine at once. */
    public void rejected(String keyId, String error) {
        Instant now = clock.instant();
        Duration d = settings.duration(LlmSettings.KEY_REJECTED_QUARANTINE);
        State old = states.getOrDefault(keyId, new State(0, null, null, null, null, null));
        states.put(keyId, new State(old.consecutiveFailures() + 1, now.plus(d), d, error, now, old.lastSuccessAt()));
    }

    public void reset(String id) {
        states.remove(id);
    }

    public State state(String id) {
        return states.getOrDefault(id, new State(0, null, null, null, null, null));
    }

    public Map<String, State> snapshot() {
        return new LinkedHashMap<>(states);
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }
}
