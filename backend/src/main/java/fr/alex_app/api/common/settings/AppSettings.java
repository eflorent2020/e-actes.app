package fr.alex_app.api.common.settings;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Typed runtime settings (alex.app_setting): the default comes from the code, the table only holds what an admin
 * changed, every value is checked against its bounds, and a change applies at once (memory cache reloaded).
 */
@Component
public class AppSettings {

    public record View(String key, String kind, Object value, Object defaultValue, Object min, Object max,
            String description, UUID updatedBy, Instant updatedAt) {
    }

    private record Stored(Object value, UUID updatedBy, Instant updatedAt) {
    }

    private final Map<String, SettingDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, Stored> overrides = new ConcurrentHashMap<>();
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final AdminEvents events;
    private final Clock clock;

    public AppSettings(List<SettingDefinitions> modules, JdbcClient jdbc, JsonMapper json, AdminEvents events,
            Clock clock) {
        modules.stream().flatMap(m -> m.definitions().stream()).forEach(d -> definitions.put(d.key(), d));
        this.jdbc = jdbc;
        this.json = json;
        this.events = events;
        this.clock = clock;
        reload();
    }

    public Duration duration(String key) {
        return (Duration) value(key);
    }

    public long number(String key) {
        return (Long) value(key);
    }

    private Object value(String key) {
        SettingDefinition d = definitions.get(key);
        if (d == null) {
            throw new IllegalArgumentException("unknown setting " + key);
        }
        Stored s = overrides.get(key);
        return s == null ? d.defaultValue() : s.value();
    }

    public List<View> list() {
        List<View> out = new ArrayList<>();
        definitions.values().forEach(d -> {
            Stored s = overrides.get(d.key());
            out.add(new View(d.key(), d.kind().name(), d.render(s == null ? d.defaultValue() : s.value()),
                    d.render(d.defaultValue()), d.render(d.min()), d.render(d.max()), d.description(),
                    s == null ? null : s.updatedBy(), s == null ? null : s.updatedAt()));
        });
        return out;
    }

    /** Several keys at once, all checked before any is written; `null` puts a key back to its default. */
    @Transactional
    public List<View> update(UUID adminId, Map<String, Object> changes) {
        List<ApiException.FieldError> errors = new ArrayList<>();
        Map<String, Object> parsed = new LinkedHashMap<>();
        changes.forEach((key, raw) -> {
            SettingDefinition d = definitions.get(key);
            if (d == null) {
                errors.add(new ApiException.FieldError(key, "UNKNOWN_SETTING", "No such setting."));
                return;
            }
            try {
                parsed.put(key, raw == null ? null : d.parse(raw));
            } catch (RuntimeException e) {
                errors.add(new ApiException.FieldError(key, "OUT_OF_BOUNDS", e.getMessage()));
            }
        });
        if (!errors.isEmpty()) {
            throw ApiException.validation(errors);
        }
        Instant now = clock.instant();
        parsed.forEach((key, value) -> {
            if (value == null) {
                jdbc.sql("DELETE FROM app_setting WHERE key = :key").param("key", key).update();
            } else {
                jdbc.sql("""
                        INSERT INTO app_setting (key, value, updated_by, updated_at)
                        VALUES (:key, CAST(:value AS jsonb), :admin, :now)
                        ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_by = :admin, updated_at = :now""")
                        .param("key", key).param("value", json.writeValueAsString(definitions.get(key).render(value)))
                        .param("admin", adminId).param("now", ts(now)).update();
            }
        });
        Map<String, Object> detail = new LinkedHashMap<>();
        parsed.forEach((k, v) -> detail.put(k, v == null ? "default" : String.valueOf(definitions.get(k).render(v))));
        events.record(adminId, "settings", "SETTINGS_CHANGED", detail, now);
        reload();
        return list();
    }

    public void reload() {
        Map<String, Stored> fresh = new LinkedHashMap<>();
        jdbc.sql("SELECT key, value::text AS value, updated_by, updated_at FROM app_setting")
                .query((rs, n) -> {
                    SettingDefinition d = definitions.get(rs.getString("key"));
                    if (d != null) {
                        Object raw = json.readValue(rs.getString("value"), Object.class);
                        fresh.put(d.key(), new Stored(d.parse(raw), rs.getObject("updated_by", UUID.class),
                                instant(rs, "updated_at")));
                    }
                    return null;
                }).list();
        overrides.clear();
        overrides.putAll(fresh);
    }
}
