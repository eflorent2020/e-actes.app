package fr.alex_app.api.backup.storage;

import java.net.URL;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.ChecksumMode;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListMultipartUploadsRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * The backup's objects in S3 (BACKUP-SPEC.md §2): {@code <prefix>u/<storage_prefix>/o/<objectId hex>}. Devices
 * upload and download directly with presigned URLs; the API never sees a content. An upload URL fixes the size and the
 * SHA-256 of the ciphertext (signed headers): S3 refuses any other body.
 */
@Component
public class S3ObjectStorage {

    private static final Pattern STORAGE_PREFIX = Pattern.compile("^[0-9a-f]{32}$");

    /** A presigned upload: the URL, the headers the device must send exactly, and when the URL expires. */
    public record Upload(URL url, Map<String, List<String>> headers, Instant expiresAt) {
    }

    /** What S3 holds for an object: its size and, if the host returns it, its SHA-256 (base64). */
    public record Head(long size, String sha256Base64) {
    }

    private final BackupStorageProperties config;
    private final S3Client api;
    private final S3Client gc;
    private final S3Presigner presigner;

    public S3ObjectStorage(BackupStorageProperties config) {
        this.config = config;
        this.api = config.configured() ? client(config.accessKey(), config.secretKey()) : null;
        this.gc = config.gcConfigured() ? client(config.gcAccessKey(), config.gcSecretKey()) : null;
        this.presigner = config.configured() ? presigner() : null;
    }

    private S3Client client(String accessKey, String secretKey) {
        var builder = S3Client.builder().region(Region.of(config.region()))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .httpClient(UrlConnectionHttpClient.create()).forcePathStyle(config.pathStyle())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
        if (config.endpoint() != null) {
            builder.endpointOverride(config.endpoint());
        }
        return builder.build();
    }

    private S3Presigner presigner() {
        var builder = S3Presigner.builder().region(Region.of(config.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(config.accessKey(), config.secretKey())))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(config.pathStyle()).build());
        if (config.endpoint() != null) {
            builder.endpointOverride(config.endpoint());
        }
        return builder.build();
    }

    public boolean available() {
        return api != null;
    }

    String key(String storagePrefix, byte[] objectId) {
        if (!STORAGE_PREFIX.matcher(storagePrefix).matches() || objectId.length != 16) {
            throw new IllegalArgumentException("storage prefix of 32 hex digits and 16-byte object id expected");
        }
        return config.prefix() + "u/" + storagePrefix + "/o/" + HexFormat.of().formatHex(objectId);
    }

    private String folder(String storagePrefix) {
        if (!STORAGE_PREFIX.matcher(storagePrefix).matches()) {
            throw new IllegalArgumentException("storage prefix of 32 hex digits expected");
        }
        return config.prefix() + "u/" + storagePrefix + "/";
    }

    private S3Client api() {
        if (api == null) {
            throw new IllegalStateException("backup storage not configured (EACTES_BACKUP_S3_*)");
        }
        return api;
    }

    /** Presigned PUT bound to this size and SHA-256 (32 bytes): the device must send these headers unchanged. */
    public Upload presignPut(String storagePrefix, byte[] objectId, long size, byte[] sha256) {
        api();
        PutObjectRequest put = PutObjectRequest.builder().bucket(config.bucket()).key(key(storagePrefix, objectId))
                .contentLength(size).checksumSHA256(Base64.getEncoder().encodeToString(sha256)).build();
        PresignedPutObjectRequest signed = presigner.presignPutObject(
                PutObjectPresignRequest.builder().signatureDuration(config.presignTtl()).putObjectRequest(put).build());
        return new Upload(signed.url(), signed.signedHeaders(), signed.expiration());
    }

    /** Presigned GET of an object. */
    public URL presignGet(String storagePrefix, byte[] objectId) {
        api();
        GetObjectRequest get = GetObjectRequest.builder().bucket(config.bucket()).key(key(storagePrefix, objectId)).build();
        return presigner.presignGetObject(GetObjectPresignRequest.builder().signatureDuration(config.presignTtl())
                .getObjectRequest(get).build()).url();
    }

    /** The object as S3 holds it, or empty if it is not there (upload not done, or erased). */
    public Optional<Head> head(String storagePrefix, byte[] objectId) {
        try {
            HeadObjectResponse r = api().headObject(HeadObjectRequest.builder().bucket(config.bucket())
                    .key(key(storagePrefix, objectId)).checksumMode(ChecksumMode.ENABLED).build());
            return Optional.of(new Head(r.contentLength(), r.checksumSHA256()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /**
     * Erases everything under a mirror's prefix (objects and unfinished multipart uploads), with the erasing task's
     * credentials. Idempotent. Returns the number of objects deleted.
     */
    public int deletePrefix(String storagePrefix) {
        if (gc == null) {
            throw new IllegalStateException("backup erasing credentials not configured (EACTES_BACKUP_S3_GC_*)");
        }
        String folder = folder(storagePrefix);
        int deleted = 0;
        for (var page : gc.listObjectsV2Paginator(ListObjectsV2Request.builder().bucket(config.bucket()).prefix(folder).build())) {
            List<ObjectIdentifier> ids = new ArrayList<>();
            page.contents().forEach(o -> ids.add(ObjectIdentifier.builder().key(o.key()).build()));
            if (!ids.isEmpty()) {
                gc.deleteObjects(DeleteObjectsRequest.builder().bucket(config.bucket())
                        .delete(Delete.builder().objects(ids).quiet(true).build()).build());
                deleted += ids.size();
            }
        }
        gc.listMultipartUploads(ListMultipartUploadsRequest.builder().bucket(config.bucket()).prefix(folder).build())
                .uploads().forEach(u -> gc.abortMultipartUpload(AbortMultipartUploadRequest.builder()
                        .bucket(config.bucket()).key(u.key()).uploadId(u.uploadId()).build()));
        return deleted;
    }

    /** Erases one object (erasing task's credentials). Idempotent. */
    public void deleteObject(String storagePrefix, byte[] objectId) {
        gc().deleteObject(software.amazon.awssdk.services.s3.model.DeleteObjectRequest.builder().bucket(config.bucket())
                .key(key(storagePrefix, objectId)).build());
    }

    /** A key under a mirror's prefix: the object id it names (null if not an object key) and when it was written. */
    public record Listed(byte[] objectId, Instant lastModified, long size) {
    }

    /** Every object under a mirror's prefix (reconciliation with the database). */
    public List<Listed> list(String storagePrefix) {
        String folder = folder(storagePrefix) + "o/";
        List<Listed> out = new ArrayList<>();
        for (var page : gc().listObjectsV2Paginator(ListObjectsV2Request.builder().bucket(config.bucket()).prefix(folder).build())) {
            page.contents().forEach(o -> {
                String hex = o.key().substring(folder.length());
                byte[] id = hex.matches("^[0-9a-f]{32}$") ? HexFormat.of().parseHex(hex) : null;
                out.add(new Listed(id, o.lastModified(), o.size()));
            });
        }
        return out;
    }

    private S3Client gc() {
        if (gc == null) {
            throw new IllegalStateException("backup erasing credentials not configured (EACTES_BACKUP_S3_GC_*)");
        }
        return gc;
    }

    @PreDestroy
    void close() {
        if (api != null) {
            api.close();
            presigner.close();
        }
        if (gc != null) {
            gc.close();
        }
    }
}
