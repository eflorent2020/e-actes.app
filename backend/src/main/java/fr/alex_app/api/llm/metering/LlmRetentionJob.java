package fr.alex_app.api.llm.metering;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.llm.LlmSettings;

/**
 * The request log is kept 3 months before the account's last activity, and an inactive account's log until 6
 * months after it (CONCEPTION-model-router.md §13): one rule, `created_at < last − history` or
 * `last < now − after-last-activity`. Last activity = last request or last login. PENDING rows are left to the
 * sweeper; periods (monthly aggregates) are kept.
 */
@Component
public class LlmRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(LlmRetentionJob.class);

    private final JdbcClient jdbc;
    private final AppSettings settings;
    private final Clock clock;

    public LlmRetentionJob(JdbcClient jdbc, AppSettings settings, Clock clock) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.clock = clock;
    }

    @Scheduled(cron = "0 27 3 * * *", zone = "Europe/Paris")
    @Transactional
    public int purge() {
        int deleted = jdbc.sql("""
                WITH activity AS (
                    SELECT a.id AS user_id, GREATEST(COALESCE(a.last_login_at, '-infinity'::timestamptz),
                           (SELECT max(x.created_at) FROM llm_usage x WHERE x.user_id = a.id)) AS last
                    FROM app_user a WHERE EXISTS (SELECT 1 FROM llm_usage y WHERE y.user_id = a.id))
                DELETE FROM llm_usage u USING activity act
                WHERE u.user_id = act.user_id AND u.status <> 'PENDING'
                  AND (u.created_at < act.last - make_interval(secs => :history)
                       OR act.last < CAST(:now AS timestamptz) - make_interval(secs => :after))""")
                .param("history", settings.duration(LlmSettings.RETENTION_HISTORY).toSeconds())
                .param("after", settings.duration(LlmSettings.RETENTION_AFTER_LAST_ACTIVITY).toSeconds())
                .param("now", ts(clock.instant())).update();
        if (deleted > 0) {
            log.info("llm retention: {} request rows erased", deleted);
        }
        return deleted;
    }
}
