package fr.alex_app.api.llm.routing;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

import fr.alex_app.api.llm.config.LlmConfig.KeyStrategy;
import fr.alex_app.api.llm.config.LlmConfig.Provider;
import fr.alex_app.api.llm.config.LlmConfig.ProviderKey;
import fr.alex_app.api.llm.config.LlmConfigRepository;

/**
 * Which keys of a provider to try, in which order (CONCEPTION-model-router.md §5.6): PRIORITY (rank order), STICKY
 * (one account always starts on the same key: the provider's prompt cache stays warm), ROUND_ROBIN (load spread).
 * A key at its `rpm_limit` this minute or in quarantine goes last.
 */
@Component
public class KeySelector {

    private record Minute(long minute, int count) {
    }

    private final LlmConfigRepository config;
    private final RouteHealth health;
    private final Clock clock;
    private final Map<UUID, AtomicInteger> roundRobin = new ConcurrentHashMap<>();
    private final Map<UUID, Minute> perMinute = new ConcurrentHashMap<>();

    public KeySelector(LlmConfigRepository config, RouteHealth health, Clock clock) {
        this.config = config;
        this.health = health;
        this.clock = clock;
    }

    public List<ProviderKey> order(Provider provider, UUID userId) {
        List<ProviderKey> keys = config.keys(provider.id()).stream().filter(ProviderKey::enabled).toList();
        List<ProviderKey> rotated = rotate(keys, start(provider, userId, keys.size()));
        List<ProviderKey> ready = new ArrayList<>();
        List<ProviderKey> later = new ArrayList<>();
        for (ProviderKey k : rotated) {
            boolean busy = k.rpmLimit() != null && used(k.id()) >= k.rpmLimit();
            (busy || health.quarantined(RouteHealth.key(k.id())) ? later : ready).add(k);
        }
        ready.addAll(later);
        return ready;
    }

    /** Counts one request on a key for its per-minute limit. */
    public void count(UUID keyId) {
        long minute = clock.millis() / 60_000;
        perMinute.compute(keyId, (k, m) -> m == null || m.minute() != minute ? new Minute(minute, 1)
                : new Minute(minute, m.count() + 1));
    }

    private int used(UUID keyId) {
        Minute m = perMinute.get(keyId);
        return m == null || m.minute() != clock.millis() / 60_000 ? 0 : m.count();
    }

    private int start(Provider provider, UUID userId, int size) {
        if (size == 0) {
            return 0;
        }
        return switch (provider.keyStrategy() == null ? KeyStrategy.PRIORITY : provider.keyStrategy()) {
            case PRIORITY -> 0;
            case STICKY -> Math.floorMod(userId.hashCode(), size);
            case ROUND_ROBIN -> Math.floorMod(roundRobin.computeIfAbsent(provider.id(), x -> new AtomicInteger())
                    .getAndIncrement(), size);
        };
    }

    /** The list starting at `start`, wrapping around. (pure, tested) */
    static <T> List<T> rotate(List<T> list, int start) {
        List<T> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(list.get((start + i) % list.size()));
        }
        return out;
    }
}
