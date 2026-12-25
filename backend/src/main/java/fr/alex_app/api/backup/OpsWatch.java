package fr.alex_app.api.backup;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * Watches the jobs run outside the API (plugin's BACKUP-SPEC.md §10.2): at 6:00, Paris time, the database backup of
 * the day (deploy/db-backup.sh, heartbeat in ops_job) must exist, or the admins get an email. On where the backup is
 * expected only (EACTES_DB_BACKUP_WATCH=true in production).
 */
@Component
public class OpsWatch {

    private static final Logger log = LoggerFactory.getLogger(OpsWatch.class);

    private final JdbcClient jdbc;
    private final Outbox outbox;
    private final Clock clock;
    private final boolean enabled;

    public OpsWatch(JdbcClient jdbc, Outbox outbox, Clock clock, @Value("${eactes.ops.db-backup-watch:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.clock = clock;
        this.enabled = enabled;
    }

    /** Is the last backup of today (Paris)? (pure, tested) */
    static boolean backedUpToday(Instant last, Instant now) {
        return last != null && LocalDate.ofInstant(last, BackupMaintenance.PARIS).equals(LocalDate.ofInstant(now, BackupMaintenance.PARIS));
    }

    @Scheduled(cron = "0 0 6 * * *", zone = "Europe/Paris")
    @Transactional
    public void check() {
        if (!enabled) {
            return;
        }
        Instant now = clock.instant();
        Instant last = jdbc.sql("SELECT finished_at FROM ops_job WHERE job = 'db-backup'")
                .query((rs, n) -> rs.getTimestamp(1).toInstant()).optional().orElse(null);
        if (backedUpToday(last, now)) {
            return;
        }
        log.error("database backup missing today (last: {})", last);
        record Admin(UUID id, String email, String locale) {
        }
        List<Admin> admins = jdbc.sql("SELECT id, email, locale FROM app_user WHERE 'ADMIN' = ANY (roles)")
                .query((rs, n) -> new Admin(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))).list();
        for (Admin a : admins) {
            outbox.enqueue(a.id(), a.email(), Template.OPS_DB_BACKUP_MISSING, a.locale(), Map.of(), now);
        }
    }
}
