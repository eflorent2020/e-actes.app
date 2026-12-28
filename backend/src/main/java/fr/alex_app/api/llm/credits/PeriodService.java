package fr.alex_app.api.llm.credits;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import fr.alex_app.api.llm.metering.UsageMeter;

/**
 * The periods of included credits (CONCEPTION-model-router.md §8.4, §20.2): opened by the AI subscription at its
 * own dates (the trial being one period), closed at its end or at a downgrade; for an admin's access, the calendar
 * month in Paris time, opened at the first request. The current period is the open one covering now, the latest
 * started first.
 */
@Component
public class PeriodService {

    public record Period(Instant start, Instant end, String source, long allowance, long allowanceSpent, long reserved,
            UUID planId) {

        public long available() {
            return Math.max(0, allowance - allowanceSpent - reserved);
        }
    }

    private final JdbcClient jdbc;

    public PeriodService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The current period, locked; a calendar one is opened with `calendarAllowance` when none covers now. */
    public Period currentForUpdate(UUID user, UUID planId, long calendarAllowance, Instant now) {
        Optional<Period> open = jdbc.sql("""
                SELECT * FROM llm_usage_period WHERE user_id = :u AND period_start <= :now AND period_end > :now
                  AND closed_at IS NULL ORDER BY period_start DESC LIMIT 1 FOR UPDATE""")
                .param("u", user).param("now", ts(now)).query(this::map).optional();
        if (open.isPresent()) {
            return open.get();
        }
        UsageMeter.Period p = UsageMeter.Period.calendar(now);
        jdbc.sql("""
                INSERT INTO llm_usage_period (user_id, period_start, period_end, source, plan_id, allowance_micro_eur)
                VALUES (:u, :start, :end, 'CALENDAR', :plan, :allowance) ON CONFLICT DO NOTHING""")
                .param("u", user).param("start", ts(p.start())).param("end", ts(p.end())).param("plan", planId)
                .param("allowance", calendarAllowance).update();
        return jdbc.sql("SELECT * FROM llm_usage_period WHERE user_id = :u AND period_start = :start FOR UPDATE")
                .param("u", user).param("start", ts(p.start())).query(this::map).single();
    }

    public Period lock(UUID user, Instant start) {
        return jdbc.sql("SELECT * FROM llm_usage_period WHERE user_id = :u AND period_start = :start FOR UPDATE")
                .param("u", user).param("start", ts(start)).query(this::map).single();
    }

    /** The current period without opening one (reading). */
    public Optional<Period> current(UUID user, Instant now) {
        Optional<Period> open = jdbc.sql("""
                SELECT * FROM llm_usage_period WHERE user_id = :u AND period_start <= :now AND period_end > :now
                  AND closed_at IS NULL ORDER BY period_start DESC LIMIT 1""")
                .param("u", user).param("now", ts(now)).query(this::map).optional();
        if (open.isPresent()) {
            return open;
        }
        return jdbc.sql("SELECT * FROM llm_usage_period WHERE user_id = :u AND period_start = :start")
                .param("u", user).param("start", ts(UsageMeter.Period.calendar(now).start())).query(this::map).optional();
    }

    /**
     * Opens a subscription period with its included credits frozen; the periods still open that cover now are
     * closed (their unused credits are not carried over).
     */
    public void openSubscription(UUID user, Instant start, Instant end, UUID planId, long allowance, Instant now) {
        jdbc.sql("""
                UPDATE llm_usage_period SET closed_at = :now
                WHERE user_id = :u AND closed_at IS NULL AND period_start <> :start AND period_end > :now""")
                .param("u", user).param("start", ts(start)).param("now", ts(now)).update();
        jdbc.sql("""
                INSERT INTO llm_usage_period (user_id, period_start, period_end, source, plan_id, allowance_micro_eur)
                VALUES (:u, :start, :end, 'SUBSCRIPTION', :plan, :allowance)
                ON CONFLICT (user_id, period_start) DO UPDATE SET closed_at = NULL""")
                .param("u", user).param("start", ts(start)).param("end", ts(end)).param("plan", planId)
                .param("allowance", allowance).update();
    }

    /** The subscription's periods still open end now (end of subscription, downgrade). */
    public void closeSubscription(UUID user, Instant now) {
        jdbc.sql("""
                UPDATE llm_usage_period SET closed_at = :now
                WHERE user_id = :u AND source = 'SUBSCRIPTION' AND closed_at IS NULL AND period_end > :now""")
                .param("u", user).param("now", ts(now)).update();
    }

    private Period map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Period(instant(rs, "period_start"), instant(rs, "period_end"), rs.getString("source"),
                rs.getLong("allowance_micro_eur"), rs.getLong("allowance_spent_micro_eur"), rs.getLong("reserved_micro_eur"),
                rs.getObject("plan_id", UUID.class));
    }
}
