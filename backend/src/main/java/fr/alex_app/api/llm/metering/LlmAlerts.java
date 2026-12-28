package fr.alex_app.api.llm.metering;

import static fr.alex_app.api.common.Sql.ts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.llm.LlmSettings;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * Consumption emails (CONCEPTION-model-router.md §10): to the account when its included credits cross a threshold
 * of its plan (once per period and threshold; below 100 % only if it did not opt out), to the admins when the
 * month's purchase cost crosses a multiple of `llm.admin-spend-alert-eur` and when a route, a key or every route
 * fails (at most once an hour each).
 */
@Component
public class LlmAlerts {

    private final JdbcClient jdbc;
    private final Outbox outbox;
    private final AdminEvents admins;
    private final AppSettings settings;
    private final AlexProperties properties;
    private final Clock clock;

    public LlmAlerts(JdbcClient jdbc, Outbox outbox, AdminEvents admins, AppSettings settings,
            AlexProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.admins = admins;
        this.settings = settings;
        this.properties = properties;
        this.clock = clock;
    }

    /** After a debit, inside its transaction. */
    public void afterDebit(UUID user, Instant periodStart, long allowance, long before, long after, long cost,
            Instant now) {
        if (allowance > 0 && after > before) {
            List<Integer> thresholds = jdbc.sql("""
                    SELECT p.alert_thresholds FROM llm_usage_period u JOIN llm_plan p ON p.id = u.plan_id
                    WHERE u.user_id = :u AND u.period_start = :start""")
                    .param("u", user).param("start", ts(periodStart))
                    .query((rs, n) -> List.of((Integer[]) rs.getArray(1).getArray())).optional().orElse(List.of(80, 100));
            for (int t : crossed(thresholds, allowance, before, after)) {
                send(user, periodStart, t, allowance, after);
            }
        }
        if (cost > 0) {
            spend(now);
        }
    }

    /** Marker of llm_alert: included credits and wallet both used up (once per period). */
    static final int ALL_USED = 1000;

    /** A request refused for lack of credits (included and wallet): LLM_BUDGET_REACHED, once per period. */
    public void refused(UUID user, Instant periodStart, long allowance) {
        send(user, periodStart, ALL_USED, allowance, allowance);
    }

    /**
     * After a debit on the wallet: LLM_WALLET_LOW when it goes under 10 % of the last purchase (once per lot), and
     * LLM_BUDGET_REACHED once nothing is left to spend.
     */
    public void afterWallet(UUID user, Instant periodStart, long consumed, long spendableAfter, Instant now) {
        if (consumed <= 0) {
            return;
        }
        if (spendableAfter <= 0) {
            send(user, periodStart, ALL_USED, 0, 0);
            return;
        }
        jdbc.sql("""
                SELECT id, credits_micro_eur FROM llm_credit_lot WHERE user_id = :u AND source = 'PURCHASE'
                ORDER BY created_at DESC LIMIT 1""").param("u", user)
                .query((rs, n) -> new Object[] {rs.getObject(1, UUID.class), rs.getLong(2)}).optional().ifPresent(l -> {
                    long credits = (Long) l[1];
                    if (spendableAfter * 10 < credits && jdbc.sql("""
                            UPDATE llm_credit_lot SET low_notified_at = :now WHERE id = :id AND low_notified_at IS NULL""")
                            .param("id", l[0]).param("now", ts(now)).update() > 0) {
                        mail(user, Template.LLM_WALLET_LOW, Map.of("remaining", euros(spendableAfter),
                                "bought", euros(credits)));
                    }
                });
    }

    /** Thresholds (percent) crossed from `before` to `after`. (pure, tested) */
    static List<Integer> crossed(List<Integer> thresholds, long allowance, long before, long after) {
        return thresholds.stream().filter(t -> before * 100 < (long) t * allowance && after * 100 >= (long) t * allowance)
                .sorted().toList();
    }

    private void send(UUID user, Instant periodStart, int threshold, long allowance, long used) {
        Boolean optOut = jdbc.sql("SELECT alerts_opt_out FROM llm_user_limit WHERE user_id = :u").param("u", user)
                .query(Boolean.class).optional().orElse(false);
        if (threshold < 100 && optOut) {
            return;
        }
        int inserted = jdbc.sql("""
                INSERT INTO llm_alert (user_id, period_start, threshold, sent_at) VALUES (:u, :start, :t, :now)
                ON CONFLICT DO NOTHING""")
                .param("u", user).param("start", ts(periodStart)).param("t", threshold).param("now", ts(clock.instant()))
                .update();
        if (inserted == 0) {
            return;
        }
        Template template;
        if (threshold == ALL_USED) {
            template = Template.LLM_BUDGET_REACHED;
        } else if (threshold >= 100) {
            // the included credits are used up: consumption goes on with the wallet, if it has any
            template = walletSpendable(user) > 0 ? Template.LLM_ALLOWANCE_USED : Template.LLM_BUDGET_REACHED;
        } else {
            template = Template.LLM_BUDGET_THRESHOLD;
        }
        mail(user, template, Map.of("percent", Integer.toString(Math.min(threshold, 100)), "used", euros(used),
                "budget", euros(allowance)));
    }

    private long walletSpendable(UUID user) {
        return jdbc.sql("""
                SELECT GREATEST(0, LEAST(
                    (SELECT COALESCE(sum(remaining_micro_eur), 0) FROM llm_credit_lot
                     WHERE user_id = :u AND NOT frozen AND expires_at > :now),
                    COALESCE((SELECT available_micro_eur FROM llm_wallet WHERE user_id = :u), 0))
                  - COALESCE((SELECT reserved_micro_eur FROM llm_wallet WHERE user_id = :u), 0))""")
                .param("u", user).param("now", ts(clock.instant())).query(Long.class).single();
    }

    void mail(UUID user, Template template, Map<String, String> params) {
        var who = jdbc.sql("SELECT email, locale FROM app_user WHERE id = :u").param("u", user)
                .query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)}).optional().orElse(null);
        if (who == null) {
            return;
        }
        Map<String, String> all = new java.util.HashMap<>(params);
        all.put("link", properties.publicUrl().resolve("/compte/assistant-ia").toString());
        outbox.enqueue(user, who[0], template, who[1], all, clock.instant());
    }

    private void spend(Instant now) {
        long step = settings.number(LlmSettings.ADMIN_SPEND_ALERT_EUR) * 1_000_000;
        var month = UsageMeter.Period.calendar(now);
        long total = jdbc.sql("SELECT COALESCE(sum(cost_micro_eur), 0) FROM llm_usage WHERE created_at >= :start")
                .param("start", ts(month.start())).query(Long.class).single();
        long level = total / step;
        if (level < 1) {
            return;
        }
        String subject = month.start() + ":" + level;
        if (once("ADMIN_SPEND", subject, null)) {
            admins.emailAdmins(Template.LLM_ADMIN_SPEND, Map.of("amount", euros(level * step)), now);
        }
    }

    public void routeDown(String route) {
        if (once("ROUTE_DOWN", route, java.time.Duration.ofHours(1))) {
            admins.emailAdmins(Template.LLM_ADMIN_ROUTE_DOWN, Map.of("route", route), clock.instant());
        }
    }

    public void keyRejected(String label) {
        if (once("KEY_REJECTED", label, java.time.Duration.ofHours(1))) {
            admins.emailAdmins(Template.LLM_ADMIN_PROVIDER_KEY_REJECTED, Map.of("key", label), clock.instant());
        }
    }

    public void noRoute() {
        if (once("NO_ROUTE", "all", java.time.Duration.ofHours(1))) {
            admins.emailAdmins(Template.LLM_ADMIN_NO_ROUTE, Map.of(), clock.instant());
        }
    }

    /** Records an ops alert unless one with this subject was sent within `within` (null: ever). */
    private boolean once(String kind, String subject, java.time.Duration within) {
        Instant now = clock.instant();
        boolean recent = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM llm_ops_alert WHERE kind = :k AND subject = :s
                AND (CAST(:since AS timestamptz) IS NULL OR sent_at > :since))""")
                .param("k", kind).param("s", subject).param("since", within == null ? null : ts(now.minus(within)))
                .query(Boolean.class).single();
        if (recent) {
            return false;
        }
        jdbc.sql("INSERT INTO llm_ops_alert (kind, subject, sent_at) VALUES (:k, :s, :now)")
                .param("k", kind).param("s", subject).param("now", ts(now)).update();
        return true;
    }

    static String euros(long micro) {
        return BigDecimal.valueOf(micro).divide(BigDecimal.valueOf(1_000_000), 2, RoundingMode.HALF_UP).toPlainString()
                .replace('.', ',');
    }
}
