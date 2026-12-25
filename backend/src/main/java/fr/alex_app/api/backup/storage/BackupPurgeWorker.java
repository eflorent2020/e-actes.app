package fr.alex_app.api.backup.storage;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import fr.alex_app.api.backup.BackupPurge;

/**
 * Erases the S3 prefixes queued in backup_purge (account deleted, mirror replaced): right after the deleting
 * transaction commits ({@link BackupPurge.Queued}), and every minute for what failed or was queued while the
 * storage was down. A prefix leaves the queue only once S3 holds nothing under it. The log carries counts, never
 * an account.
 */
@Component
public class BackupPurgeWorker {

    private static final Logger log = LoggerFactory.getLogger(BackupPurgeWorker.class);

    private final JdbcClient jdbc;
    private final S3ObjectStorage storage;
    private final AtomicBoolean running = new AtomicBoolean();

    public BackupPurgeWorker(JdbcClient jdbc, S3ObjectStorage storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    /** After the account deletion commits: erase at once, off the request thread. */
    @TransactionalEventListener
    void onQueued(BackupPurge.Queued event) {
        Thread.ofVirtual().name("backup-purge").start(this::runOnce);
    }

    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    void scheduled() {
        runOnce();
    }

    /** One pass over the queue; concurrent calls in this process are skipped (the queue is small). */
    public void runOnce() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            if (!storage.available()) {
                return;
            }
            List<String> prefixes = jdbc.sql("SELECT storage_prefix FROM backup_purge ORDER BY requested_at LIMIT 20")
                    .query(String.class).list();
            prefixes.forEach(this::erase);
        } finally {
            running.set(false);
        }
    }

    private void erase(String prefix) {
        try {
            int n = storage.deletePrefix(prefix);
            jdbc.sql("DELETE FROM backup_purge WHERE storage_prefix = :p").param("p", prefix).update();
            log.info("backup purge: {} object(s) erased", n);
        } catch (RuntimeException e) {
            jdbc.sql("UPDATE backup_purge SET attempts = attempts + 1 WHERE storage_prefix = :p").param("p", prefix).update();
            log.warn("backup purge: erasing failed, will retry ({})", e.getClass().getSimpleName());
        }
    }
}
