package fr.alex_app.api.backup;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * The backup's alerts by email (plugin's BACKUP-SPEC.md §6.1), each with a link to the account page: quota at 80 % and
 * 100 % (once per crossing), late device (once until it syncs again), quarantine, rollback detected, mirror
 * replaced, mass deletion confirmed. Never a file name.
 */
@Component
public class BackupAlerts {

    static final Duration LATE = Duration.ofDays(30);

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final Outbox outbox;
    private final AlexProperties properties;
    private final Clock clock;

    public BackupAlerts(JdbcClient jdbc, BackupRls rls, Outbox outbox, AlexProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.rls = rls;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    /** Quota level: 0 below 80 %, 1 from 80 %, 2 when full (or an upload was refused for lack of room). */
    static int level(long stored, long quota, boolean refused) {
        if (refused || (quota > 0 && stored >= quota)) {
            return 2;
        }
        return quota > 0 && stored * 10 >= quota * 8L ? 1 : 0;
    }

    /**
     * The quota level now: an alert when it rises; lowered (`mayLower`, daily) once space was freed. Its own
     * transaction, so that an alert raised just before an upload is refused is not rolled back with it.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void quota(UUID userId, int level, boolean mayLower) {
        rls.bind(userId);
        int sent = jdbc.sql("SELECT level FROM backup_alert WHERE user_id = :user AND kind = 'QUOTA'").param("user", userId)
                .query(Integer.class).optional().orElse(0);
        if (level == sent || (level < sent && !mayLower)) {
            return;
        }
        Instant now = clock.instant();
        jdbc.sql("""
                INSERT INTO backup_alert (user_id, kind, level, sent_at) VALUES (:user, 'QUOTA', :level, :now)
                ON CONFLICT (user_id, kind, coalesce(subject, '00000000-0000-0000-0000-000000000000'::uuid))
                DO UPDATE SET level = :level, sent_at = :now""")
                .param("user", userId).param("level", level).param("now", ts(now)).update();
        if (level > sent) {
            if (level == 2) {
                event(userId, "QUOTA_REACHED", null, now);
            }
            send(userId, level == 2 ? Template.BACKUP_QUOTA_FULL : Template.BACKUP_QUOTA_80, now);
        }
    }

    /** An alert in the caller's transaction (account bound). */
    void send(UUID userId, Template template, Instant now) {
        var u = jdbc.sql("SELECT email, locale FROM app_user WHERE id = :user").param("user", userId)
                .query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)}).optional().orElse(null);
        if (u == null) {
            return;
        }
        String link = UriComponentsBuilder.fromUri(properties.publicUrl()).path("/compte/sauvegardes").build().toUriString();
        outbox.enqueue(userId, u[0], template, u[1], Map.of("link", link), now);
    }

    void event(UUID userId, String kind, UUID grantId, Instant now) {
        jdbc.sql("INSERT INTO backup_event (user_id, kind, grant_id, created_at) VALUES (:user, :kind, :grant, :now)")
                .param("user", userId).param("kind", kind).param("grant", grantId).param("now", ts(now)).update();
    }

    /** Daily: devices without any reception for 30 days, alerted once until they sync again. Returns how many. */
    int lateDevices(UUID userId, Instant now) {
        List<UUID> late = jdbc.sql("""
                SELECT d.grant_id FROM backup_device d JOIN oauth_grant g ON g.id = d.grant_id
                WHERE d.user_id = :user AND g.revoked_at IS NULL AND g.expires_at > :now
                AND coalesce(d.last_pull_at, d.status_at) < :cutoff
                AND NOT EXISTS (SELECT 1 FROM backup_alert a WHERE a.user_id = d.user_id AND a.kind = 'DEVICE_LATE'
                    AND a.subject = d.grant_id AND a.sent_at > coalesce(d.last_pull_at, d.status_at))""")
                .param("user", userId).param("now", ts(now)).param("cutoff", ts(now.minus(LATE))).query(UUID.class).list();
        for (UUID grant : late) {
            jdbc.sql("""
                    INSERT INTO backup_alert (user_id, kind, subject, sent_at) VALUES (:user, 'DEVICE_LATE', :grant, :now)
                    ON CONFLICT (user_id, kind, coalesce(subject, '00000000-0000-0000-0000-000000000000'::uuid))
                    DO UPDATE SET sent_at = :now""")
                    .param("user", userId).param("grant", grant).param("now", ts(now)).update();
        }
        if (!late.isEmpty()) {
            send(userId, Template.BACKUP_DEVICE_LATE, now);
        }
        return late.size();
    }
}
