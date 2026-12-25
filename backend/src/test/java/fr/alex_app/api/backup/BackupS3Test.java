package fr.alex_app.api.backup;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import fr.alex_app.api.IntegrationTest;

/** The whole application with a real S3-compatible store (one Garage and one Spring context for every subclass). */
abstract class BackupS3Test extends IntegrationTest {

    static final GarageContainer GARAGE = new GarageContainer();

    static {
        GARAGE.start();
    }

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("eactes.backup.s3.endpoint", GARAGE::endpoint);
        registry.add("eactes.backup.s3.region", () -> "garage");
        registry.add("eactes.backup.s3.bucket", () -> GarageContainer.BUCKET);
        registry.add("eactes.backup.s3.path-style", () -> "true");
        registry.add("eactes.backup.s3.access-key", () -> GarageContainer.API_KEY);
        registry.add("eactes.backup.s3.secret-key", () -> GarageContainer.API_SECRET);
        registry.add("eactes.backup.s3.gc-access-key", () -> GarageContainer.GC_KEY);
        registry.add("eactes.backup.s3.gc-secret-key", () -> GarageContainer.GC_SECRET);
    }
}
