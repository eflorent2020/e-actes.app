package fr.alex_app.api.common;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import fr.alex_app.api.config.EactesProperties;

/**
 * In-memory fixed-window counters (`key` = what is limited: an IP, an email address, a user id, prefixed by the
 * action). The API runs as one instance, so memory is the right place; a restart resets the windows, which the
 * account lockout (in the database) does not depend on.
 */
@Component
public class RateLimiter {

    private record Window(Instant start, int count) {
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;
    private final boolean enabled;

    public RateLimiter(Clock clock, EactesProperties properties) {
        this.clock = clock;
        this.enabled = properties.rateLimit().enabled();
    }

    /** Counts one attempt; throws 429 (with Retry-After) once `limit` attempts happened within `window`. */
    public void check(String key, int limit, Duration window) {
        if (!enabled) {
            return;
        }
        Instant now = clock.instant();
        Window current = windows.compute(key, (k, w) -> w == null || !now.isBefore(w.start().plus(window))
                ? new Window(now, 1)
                : new Window(w.start(), w.count() + 1));
        if (current.count() > limit) {
            throw ApiException.rateLimited(Duration.between(now, current.start().plus(window)).plusSeconds(1));
        }
    }

    /** Drops windows idle for more than a day (the longest window used is one hour). */
    @Scheduled(fixedDelay = 10, timeUnit = java.util.concurrent.TimeUnit.MINUTES)
    void evict() {
        Instant cutoff = clock.instant().minus(Duration.ofDays(1));
        windows.values().removeIf(w -> w.start().isBefore(cutoff));
    }
}
