package fr.alex_app.api.backup;

import java.time.Instant;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Everything under `eactes.backup:` in application.yml.
 *
 * @param resource                 the OAuth resource (audience) of the backup: https://api.e-actes.app/backup, an
 *                                 identifier that also names where it is served (no separate host)
 * @param minClientVersion         plugins older than this are refused on every backup route (426 CLIENT_TOO_OLD)
 * @param nextMinClientVersion     announced next minimum, shown by the plugin ahead of time (may be null)
 * @param nextMinClientVersionAt   when it takes effect (may be null)
 * @param recommendedClientVersion latest version, for a gentle hint (may be null)
 * @param allowedFormat            highest data format plugins may write (BACKUP-SPEC.md §5.1)
 */
@ConfigurationProperties("eactes.backup")
public record BackupProperties(
        String resource,
        String minClientVersion,
        String nextMinClientVersion,
        Instant nextMinClientVersionAt,
        String recommendedClientVersion,
        int allowedFormat) {

    public BackupProperties {
        if (resource == null || resource.isBlank()) {
            resource = "https://api.e-actes.app/backup";
        }
        if (minClientVersion == null || minClientVersion.isBlank()) {
            minClientVersion = "0.0.0";
        }
        if (allowedFormat < 1) {
            allowedFormat = 1;
        }
    }
}
