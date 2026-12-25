package fr.alex_app.api.backup.storage;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The backup's S3 storage (plugin's BACKUP-SPEC.md §2.1): any S3-compatible host in production, Garage locally and
 * in tests. Two credentials: the API's (read, write; no delete in production) and the erasing task's (delete).
 *
 * @param endpoint     S3 endpoint; null for AWS itself
 * @param region       signing region
 * @param bucket       eactes-backup-prod / -staging / -dev; blank = storage not configured (backup unavailable)
 * @param prefix       key layout version, default {@code v1/}
 * @param pathStyle    path-style URLs (https://host/bucket/key), needed by most S3-compatible hosts
 * @param presignTtl   lifetime of presigned URLs (default 10 minutes)
 */
@ConfigurationProperties("eactes.backup.s3")
public record BackupStorageProperties(URI endpoint, String region, String bucket, String prefix, boolean pathStyle,
        String accessKey, String secretKey, String gcAccessKey, String gcSecretKey, Duration presignTtl) {

    public BackupStorageProperties {
        if (region == null || region.isBlank()) {
            region = "us-east-1";
        }
        if (prefix == null || prefix.isBlank()) {
            prefix = "v1/";
        }
        if (presignTtl == null) {
            presignTtl = Duration.ofMinutes(10);
        }
    }

    public boolean configured() {
        return bucket != null && !bucket.isBlank() && accessKey != null && !accessKey.isBlank();
    }

    public boolean gcConfigured() {
        return configured() && gcAccessKey != null && !gcAccessKey.isBlank();
    }
}
