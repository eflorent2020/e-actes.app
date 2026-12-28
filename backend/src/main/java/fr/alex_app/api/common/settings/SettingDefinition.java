package fr.alex_app.api.common.settings;

import java.time.Duration;

/** One runtime setting: its key, type, default (from the code) and bounds (CONCEPTION-facturation.md §F13). */
public record SettingDefinition(String key, Kind kind, Object defaultValue, Object min, Object max, String description) {

    public enum Kind {
        DURATION, INTEGER
    }

    public static SettingDefinition duration(String key, Duration def, Duration min, Duration max, String description) {
        return new SettingDefinition(key, Kind.DURATION, def, min, max, description);
    }

    public static SettingDefinition integer(String key, long def, long min, long max, String description) {
        return new SettingDefinition(key, Kind.INTEGER, def, min, max, description);
    }

    /** The value parsed from its JSON form (ISO-8601 duration or number), checked against the bounds. */
    Object parse(Object raw) {
        Object value = switch (kind) {
            case DURATION -> raw instanceof String s ? Duration.parse(s) : null;
            case INTEGER -> raw instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) ? n.longValue() : null;
        };
        if (value == null) {
            throw new IllegalArgumentException(kind == Kind.DURATION ? "an ISO-8601 duration, e.g. PT10M"
                    : "an integer");
        }
        if (compare(value, min) < 0 || compare(value, max) > 0) {
            throw new IllegalArgumentException("between " + render(min) + " and " + render(max));
        }
        return value;
    }

    Object render(Object value) {
        return value instanceof Duration d ? d.toString() : value;
    }

    @SuppressWarnings("unchecked")
    private static int compare(Object a, Object b) {
        return ((Comparable<Object>) a).compareTo(b);
    }
}
