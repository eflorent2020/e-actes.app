package fr.alex_app.api.backup;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.mail.Outbox;

/** The database backup's heartbeat, watched at 6:00 (BACKUP-SPEC.md §10.2). */
class OpsWatchTests extends IntegrationTest {

    @Autowired
    JdbcClient client;

    @Autowired
    Outbox outbox;

    @Test
    void theAdminsAreToldWhenTodaysBackupIsMissing() throws Exception {
        String email = uniqueEmail();
        registeredUser(email, "USER", "ADMIN");
        UUID admin = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        Instant now = Instant.parse("2027-03-10T05:00:00Z"); // 6:00 in Paris
        OpsWatch watch = new OpsWatch(client, outbox, Clock.fixed(now, ZoneOffset.UTC), true);
        jdbc.update("DELETE FROM ops_job");
        jdbc.update("INSERT INTO ops_job (job, finished_at) VALUES ('db-backup', ?)", java.sql.Timestamp.from(now.minusSeconds(86_400)));
        watch.check();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE user_id = ? AND template = 'OPS_DB_BACKUP_MISSING'", Integer.class, admin)).isOne();
        jdbc.update("UPDATE ops_job SET finished_at = ?", java.sql.Timestamp.from(now.minusSeconds(3 * 3600)));
        watch.check();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE user_id = ? AND template = 'OPS_DB_BACKUP_MISSING'", Integer.class, admin)).isOne();
        new OpsWatch(client, outbox, Clock.fixed(now, ZoneOffset.UTC), false).check(); // off where no backup is expected
    }

    @Test
    void todayIsTheParisDay() {
        Instant now = Instant.parse("2027-03-10T05:00:00Z");
        assertThat(OpsWatch.backedUpToday(Instant.parse("2027-03-10T02:05:00Z"), now)).isTrue();
        assertThat(OpsWatch.backedUpToday(Instant.parse("2027-03-09T22:59:00Z"), now)).isFalse(); // 23:59 the day before
        assertThat(OpsWatch.backedUpToday(Instant.parse("2027-03-09T23:01:00Z"), now)).isTrue(); // 0:01 in Paris
        assertThat(OpsWatch.backedUpToday(null, now)).isFalse();
    }
}
