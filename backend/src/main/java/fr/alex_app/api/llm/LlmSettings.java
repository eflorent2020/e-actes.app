package fr.alex_app.api.llm;

import static fr.alex_app.api.common.settings.SettingDefinition.duration;
import static fr.alex_app.api.common.settings.SettingDefinition.integer;

import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Component;

import fr.alex_app.api.common.settings.SettingDefinition;
import fr.alex_app.api.common.settings.SettingDefinitions;

/** The router's runtime settings (CONCEPTION-model-router.md §20.8), changed by admins in app_setting. */
@Component
public class LlmSettings implements SettingDefinitions {

    public static final String FAILOVER_MAX_ATTEMPTS = "llm.failover.max-attempts";
    public static final String FAILOVER_MAX_KEY_ATTEMPTS = "llm.failover.max-key-attempts";
    public static final String QUARANTINE_THRESHOLD = "llm.quarantine.threshold";
    public static final String QUARANTINE_INITIAL = "llm.quarantine.initial";
    public static final String QUARANTINE_MAX = "llm.quarantine.max";
    public static final String KEY_REJECTED_QUARANTINE = "llm.provider-key.rejected-quarantine";
    public static final String MAX_DURATION = "llm.max-duration";
    public static final String SSE_KEEPALIVE = "llm.sse-keepalive";
    public static final String ADMIN_SPEND_ALERT_EUR = "llm.admin-spend-alert-eur";
    public static final String RETENTION_HISTORY = "llm.retention.history";
    public static final String RETENTION_AFTER_LAST_ACTIVITY = "llm.retention.after-last-activity";
    public static final String KEYS_MAX_ACTIVE = "llm.keys.max-active-per-account";
    public static final String DEVICE_KEY_TTL = "llm.device-key.ttl";
    public static final String DEVICE_KEY_OVERLAP = "llm.device-key.rotation-overlap";
    public static final String CREDITS_VALIDITY = "llm.credits.validity-default";

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(
                integer(FAILOVER_MAX_ATTEMPTS, 3, 1, 5, "Routes tried for one request."),
                integer(FAILOVER_MAX_KEY_ATTEMPTS, 2, 1, 5, "Keys of one provider tried before the next route."),
                integer(QUARANTINE_THRESHOLD, 3, 1, 20, "Consecutive failures before a route or key is set aside."),
                duration(QUARANTINE_INITIAL, Duration.ofSeconds(60), Duration.ofSeconds(5), Duration.ofMinutes(30),
                        "First quarantine, doubled at each new failure."),
                duration(QUARANTINE_MAX, Duration.ofMinutes(10), Duration.ofMinutes(1), Duration.ofHours(6),
                        "Longest quarantine."),
                duration(KEY_REJECTED_QUARANTINE, Duration.ofHours(1), Duration.ofMinutes(1), Duration.ofDays(1),
                        "Quarantine of a key the provider refused (401/403)."),
                duration(MAX_DURATION, Duration.ofMinutes(10), Duration.ofMinutes(1), Duration.ofMinutes(10),
                        "Longest request, every attempt included (below spring.mvc.async.request-timeout)."),
                duration(SSE_KEEPALIVE, Duration.ofSeconds(15), Duration.ofSeconds(5), Duration.ofSeconds(60),
                        "SSE comment sent while the provider is silent."),
                integer(ADMIN_SPEND_ALERT_EUR, 100, 1, 1_000_000, "Admins emailed at each multiple of this monthly purchase cost."),
                duration(RETENTION_HISTORY, Duration.ofDays(90), Duration.ofDays(30), Duration.ofDays(400),
                        "Request log kept before the last activity."),
                duration(RETENTION_AFTER_LAST_ACTIVITY, Duration.ofDays(180), Duration.ofDays(30), Duration.ofDays(800),
                        "Request log of an inactive account kept after its last activity."),
                integer(KEYS_MAX_ACTIVE, 10, 1, 50, "Active API keys per account (devices included)."),
                duration(DEVICE_KEY_TTL, Duration.ofDays(90), Duration.ofDays(7), Duration.ofDays(365),
                        "Lifetime of a device key."),
                duration(DEVICE_KEY_OVERLAP, Duration.ofHours(24), Duration.ofMinutes(5), Duration.ofDays(7),
                        "The old device key keeps working this long after a rotation."),
                duration(CREDITS_VALIDITY, Duration.ofDays(365), Duration.ofDays(30), Duration.ofDays(1095),
                        "Validity of credits granted by an admin."));
    }
}
