package fr.alex_app.api.backup.auth;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a plugin declares on every backup request (BACKUP-SPEC.md §5.1):
 * {@code X-Eactes-Client: obsidian-plugin/<version>; formats=<min>-<max>}.
 *
 * @param version    the plugin version, three numbers (0.4.2); a pre-release suffix is ignored for comparisons
 * @param minFormat  lowest data format it reads
 * @param maxFormat  highest data format it reads and writes
 */
public record ClientVersion(String version, int minFormat, int maxFormat) {

    public static final String HEADER = "X-Eactes-Client";

    private static final Pattern VALUE = Pattern.compile(
            "^obsidian-plugin/(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})(?:-[0-9A-Za-z.-]{1,32})?;\\s*formats=(\\d{1,3})-(\\d{1,3})$");
    private static final Pattern SEMVER = Pattern.compile("^(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})");

    /** The declared client, or null when the header is missing or malformed (both refused as too old). */
    public static ClientVersion parse(String header) {
        if (header == null || header.length() > 128) {
            return null;
        }
        Matcher m = VALUE.matcher(header.trim());
        if (!m.matches()) {
            return null;
        }
        int min = Integer.parseInt(m.group(4));
        int max = Integer.parseInt(m.group(5));
        if (min < 1 || max < min) {
            return null;
        }
        return new ClientVersion(m.group(1) + "." + m.group(2) + "." + m.group(3), min, max);
    }

    /** True when this version is at least {@code minimum} (three numbers, compared numerically). */
    public boolean atLeast(String minimum) {
        return compare(version, minimum) >= 0;
    }

    static int compare(String a, String b) {
        int[] x = numbers(a);
        int[] y = numbers(b);
        for (int i = 0; i < 3; i++) {
            if (x[i] != y[i]) {
                return Integer.compare(x[i], y[i]);
            }
        }
        return 0;
    }

    private static int[] numbers(String v) {
        Matcher m = SEMVER.matcher(v);
        if (!m.find()) {
            throw new IllegalArgumentException("version x.y.z expected: " + v);
        }
        return new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
    }
}
