package fr.alex_app.api.llm.metering;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.llm.policy.Policy;

/**
 * What the account and the admins read of the consumption (CONCEPTION-model-router.md §4.4, §21): billed amounts
 * for the account (margin included, never a purchase price), costs and margins for the admins. Request rows are
 * metadata only.
 */
@Service
public class LlmUsageService {

    private static final Set<String> GROUPS = Set.of("model", "provider", "plan", "user", "day");

    private final JdbcClient jdbc;
    private final AlexProperties properties;
    private final Clock clock;

    private final fr.alex_app.api.llm.credits.PeriodService periods;
    private final fr.alex_app.api.llm.credits.Wallet wallet;

    public LlmUsageService(JdbcClient jdbc, AlexProperties properties, fr.alex_app.api.llm.credits.PeriodService periods,
            fr.alex_app.api.llm.credits.Wallet wallet, Clock clock) {
        this.periods = periods;
        this.wallet = wallet;
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    /** `GET /llm/v1/usage`: the current period of the account, and the calling key's own budget. */
    @Transactional(readOnly = true)
    public Map<String, Object> current(UUID userId, Policy policy, UUID keyId, Long keyBudget, String keyName,
            String keyPrefix) {
        Instant now = clock.instant();
        UsageMeter.Period p = periods.current(userId, now).map(x -> new UsageMeter.Period(x.start(), x.end()))
                .orElse(UsageMeter.Period.calendar(now));
        UsageMeter.Period keyMonth = UsageMeter.Period.calendar(now);
        Map<String, Object> row = jdbc.sql("""
                SELECT allowance_micro_eur, spent_micro_eur, allowance_spent_micro_eur, reserved_micro_eur, input_tokens,
                       cached_input_tokens, output_tokens, reasoning_tokens FROM llm_usage_period
                WHERE user_id = :u AND period_start = :start""")
                .param("u", userId).param("start", ts(p.start())).query().listOfRows().stream().findFirst()
                .orElse(Map.of());
        long budget = row.isEmpty() ? policy.monthlyBudgetMicroEur() : num(row, "allowance_micro_eur");
        long allowanceSpent = num(row, "allowance_spent_micro_eur");
        long reserved = num(row, "reserved_micro_eur");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", Map.of("start", p.start().toString(), "end", p.end().toString()));
        out.put("allowance", Map.of("budget_micro_eur", budget, "spent_micro_eur", allowanceSpent,
                "reserved_micro_eur", reserved));
        Map<String, Object> w = wallet.view(userId);
        out.put("wallet", w);
        out.put("spent_micro_eur", num(row, "spent_micro_eur"));
        out.put("remaining_micro_eur", Math.max(0, budget - allowanceSpent - reserved)
                + ((Number) w.get("spendable_micro_eur")).longValue());
        out.put("topup_url", properties.publicUrl().resolve("/compte/assistant-ia").toString());
        out.put("alert_thresholds_percent", policy.plan().alertThresholds());
        out.put("limits", Map.of("requests_per_minute", policy.requestsPerMinute(),
                "concurrent_streams", policy.concurrentStreams(), "eu_only", policy.euOnly()));
        out.put("tokens", Map.of("input", num(row, "input_tokens"), "cached_input", num(row, "cached_input_tokens"),
                "output", num(row, "output_tokens"), "reasoning", num(row, "reasoning_tokens")));
        out.put("by_model", jdbc.sql("""
                SELECT route_id AS model, count(*) AS requests, COALESCE(sum(billed_micro_eur), 0) AS spent_micro_eur
                FROM llm_usage WHERE user_id = :u AND period_start = :start AND kind = 'CLIENT' AND route_id IS NOT NULL
                GROUP BY route_id ORDER BY 3 DESC""").param("u", userId).param("start", ts(p.start())).query()
                .listOfRows());
        if (keyBudget != null) {
            long keySpent = jdbc.sql("SELECT COALESCE(sum(spent_micro_eur), 0) FROM llm_key_usage_period WHERE api_key_id = :k AND period_start = :start")
                    .param("k", keyId).param("start", ts(keyMonth.start())).query(Long.class).single();
            out.put("key", Map.of("name", keyName, "prefix", keyPrefix, "monthly_budget_micro_eur", keyBudget,
                    "spent_micro_eur", keySpent));
        }
        return out;
    }

    /** The account's periods (12 last), and the current one by key and by route. */
    @Transactional(readOnly = true)
    public Map<String, Object> history(UUID userId) {
        Instant now = clock.instant();
        Instant start = periods.current(userId, now).map(fr.alex_app.api.llm.credits.PeriodService.Period::start)
                .orElse(UsageMeter.Period.calendar(now).start());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("periods", jdbc.sql("""
                SELECT period_start, period_end, source, allowance_micro_eur, spent_micro_eur, allowance_spent_micro_eur,
                       requests, input_tokens, cached_input_tokens, output_tokens, reasoning_tokens
                FROM llm_usage_period WHERE user_id = :u ORDER BY period_start DESC LIMIT 12""")
                .param("u", userId).query().listOfRows());
        out.put("by_key", jdbc.sql("""
                SELECT k.id AS key_id, k.name, k.key_prefix AS prefix, k.kind, count(u.id) AS requests,
                       COALESCE(sum(u.billed_micro_eur), 0) AS spent_micro_eur
                FROM llm_usage u JOIN llm_api_key k ON k.id = u.api_key_id
                WHERE u.user_id = :u AND u.period_start = :start AND u.kind = 'CLIENT'
                GROUP BY k.id, k.name, k.key_prefix, k.kind ORDER BY 6 DESC""")
                .param("u", userId).param("start", ts(start)).query().listOfRows());
        out.put("by_model", jdbc.sql("""
                SELECT route_id AS model, count(*) AS requests, COALESCE(sum(billed_micro_eur), 0) AS spent_micro_eur
                FROM llm_usage WHERE user_id = :u AND period_start = :start AND kind = 'CLIENT' AND route_id IS NOT NULL
                GROUP BY route_id ORDER BY 3 DESC""").param("u", userId).param("start", ts(start)).query().listOfRows());
        // The current period, day by day (Paris) and model by model: the site draws the spending per day.
        out.put("by_day", jdbc.sql("""
                SELECT to_char(created_at AT TIME ZONE 'Europe/Paris', 'YYYY-MM-DD') AS day, route_id AS model,
                       count(*) AS requests, COALESCE(sum(billed_micro_eur), 0) AS spent_micro_eur
                FROM llm_usage WHERE user_id = :u AND period_start = :start AND kind = 'CLIENT' AND route_id IS NOT NULL
                GROUP BY 1, 2 ORDER BY 1, 2""").param("u", userId).param("start", ts(start)).query().listOfRows());
        Boolean optOut = jdbc.sql("SELECT alerts_opt_out FROM llm_user_limit WHERE user_id = :u").param("u", userId)
                .query(Boolean.class).optional().orElse(false);
        out.put("alerts_opt_out", Boolean.TRUE.equals(optOut));
        return out;
    }

    /** The kept request rows (date, route, tokens, billed, status), newest first; `before` pages. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> requests(UUID userId, Instant from, Instant to, Instant before, int limit) {
        return jdbc.sql("""
                SELECT id, created_at, route_id AS model, upstream_model, region, stream, status, reasoning_effort,
                       input_tokens, cached_input_tokens, output_tokens, reasoning_tokens, billed_micro_eur, attempts,
                       duration_ms, api_key_id
                FROM llm_usage WHERE user_id = :u AND kind = 'CLIENT'
                  AND (CAST(:from AS timestamptz) IS NULL OR created_at >= :from)
                  AND (CAST(:to AS timestamptz) IS NULL OR created_at < :to)
                  AND (CAST(:before AS timestamptz) IS NULL OR created_at < :before)
                ORDER BY created_at DESC LIMIT :limit""")
                .param("u", userId).param("from", ts(from)).param("to", ts(to)).param("before", ts(before))
                .param("limit", Math.min(Math.max(limit, 1), 500)).query().listOfRows();
    }

    public String requestsCsv(UUID userId, Instant from, Instant to) {
        StringBuilder csv = new StringBuilder("date;modele;statut;tokens_entree;tokens_caches;tokens_sortie;tokens_raisonnement;montant_eur\n");
        for (Map<String, Object> r : requests(userId, from, to, null, 500)) {
            csv.append(r.get("created_at")).append(';').append(r.get("model")).append(';').append(r.get("status"))
                    .append(';').append(n(r.get("input_tokens"))).append(';').append(n(r.get("cached_input_tokens")))
                    .append(';').append(n(r.get("output_tokens"))).append(';').append(n(r.get("reasoning_tokens")))
                    .append(';').append(LlmAlerts.euros(n(r.get("billed_micro_eur")))).append('\n');
        }
        return csv.toString();
    }

    @Transactional
    public void setAlertsOptOut(UUID userId, boolean optOut) {
        jdbc.sql("""
                INSERT INTO llm_user_limit (user_id, alerts_opt_out, updated_at) VALUES (:u, :o, :now)
                ON CONFLICT (user_id) DO UPDATE SET alerts_opt_out = :o, updated_at = :now""")
                .param("u", userId).param("o", optOut).param("now", ts(clock.instant())).update();
    }

    // --- admins

    /** Aggregates of the client requests: requests, tokens, purchase cost, billed, margin, failover rate. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> aggregate(Instant from, Instant to, String groupBy) {
        String g = groupBy == null ? "model" : groupBy;
        if (!GROUPS.contains(g)) {
            throw ApiException.validation("groupBy", "INVALID", "model, provider, plan, user or day.");
        }
        String key = switch (g) {
            case "provider" -> "p.code";
            case "plan" -> "pl.code";
            case "user" -> "a.email";
            case "day" -> "to_char(u.created_at AT TIME ZONE 'Europe/Paris', 'YYYY-MM-DD')";
            default -> "u.route_id";
        };
        return jdbc.sql("""
                SELECT %s AS key, count(*) AS requests, COALESCE(sum(u.input_tokens), 0) AS input_tokens,
                       COALESCE(sum(u.output_tokens), 0) AS output_tokens, COALESCE(sum(u.cost_micro_eur), 0) AS cost_micro_eur,
                       COALESCE(sum(u.billed_micro_eur), 0) AS billed_micro_eur,
                       COALESCE(sum(u.billed_micro_eur), 0) - COALESCE(sum(u.cost_micro_eur), 0) AS margin_micro_eur,
                       COALESCE(avg(CASE WHEN u.attempts > 1 THEN 1.0 ELSE 0.0 END), 0) AS failover_rate
                FROM llm_usage u LEFT JOIN llm_provider p ON p.id = u.provider_id
                LEFT JOIN llm_usage_period up ON up.user_id = u.user_id AND up.period_start = u.period_start
                LEFT JOIN llm_plan pl ON pl.id = up.plan_id LEFT JOIN app_user a ON a.id = u.user_id
                WHERE u.kind = 'CLIENT' AND u.created_at >= :from AND u.created_at < :to
                GROUP BY 1 ORDER BY billed_micro_eur DESC""".formatted(key))
                .param("from", ts(from)).param("to", ts(to)).query().listOfRows();
    }

    public String aggregateCsv(Instant from, Instant to, String groupBy) {
        StringBuilder csv = new StringBuilder("cle;requetes;tokens_entree;tokens_sortie;cout_eur;facture_eur;marge_eur\n");
        for (Map<String, Object> r : aggregate(from, to, groupBy)) {
            csv.append(r.get("key")).append(';').append(r.get("requests")).append(';').append(r.get("input_tokens"))
                    .append(';').append(r.get("output_tokens")).append(';').append(LlmAlerts.euros(n(r.get("cost_micro_eur"))))
                    .append(';').append(LlmAlerts.euros(n(r.get("billed_micro_eur")))).append(';')
                    .append(LlmAlerts.euros(n(r.get("margin_micro_eur")))).append('\n');
        }
        return csv.toString();
    }

    /** The month at a glance: cost, billed, margin, active accounts, top consumers, failovers, AI given away. */
    @Transactional(readOnly = true)
    public Map<String, Object> dashboard() {
        UsageMeter.Period p = UsageMeter.Period.calendar(clock.instant());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", Map.of("start", p.start().toString(), "end", p.end().toString()));
        out.put("totals", jdbc.sql("""
                SELECT count(*) AS requests, count(DISTINCT user_id) AS active_accounts,
                       COALESCE(sum(cost_micro_eur), 0) AS cost_micro_eur, COALESCE(sum(billed_micro_eur), 0) AS billed_micro_eur,
                       COALESCE(sum(billed_micro_eur), 0) - COALESCE(sum(cost_micro_eur), 0) AS margin_micro_eur,
                       count(*) FILTER (WHERE attempts > 1) AS failovers,
                       count(*) FILTER (WHERE status = 'ESTIMATED') AS estimated
                FROM llm_usage WHERE kind = 'CLIENT' AND created_at >= :from""").param("from", ts(p.start())).query()
                .singleRow());
        out.put("offered_cost_micro_eur", jdbc.sql("""
                SELECT COALESCE(sum(u.cost_micro_eur), 0) FROM llm_usage u
                JOIN llm_usage_period up ON up.user_id = u.user_id AND up.period_start = u.period_start
                JOIN llm_plan pl ON pl.id = up.plan_id
                WHERE u.created_at >= :start AND pl.code = 'offert'""").param("start", ts(p.start())).query(Long.class)
                .single());
        out.put("top_accounts", jdbc.sql("""
                SELECT a.email, COALESCE(sum(u.billed_micro_eur), 0) AS spent_micro_eur,
                       COALESCE(sum(u.cost_micro_eur), 0) AS cost_micro_eur, count(*) AS requests
                FROM llm_usage u JOIN app_user a ON a.id = u.user_id
                WHERE u.created_at >= :start AND u.kind = 'CLIENT'
                GROUP BY a.email ORDER BY 2 DESC LIMIT 10""")
                .param("start", ts(p.start())).query().listOfRows());
        out.put("wallets", jdbc.sql("""
                SELECT COALESCE(sum(available_micro_eur), 0) AS available_micro_eur,
                       count(*) FILTER (WHERE available_micro_eur < 0) AS negative FROM llm_wallet""").query().singleRow());
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> alerts(Instant from, Instant to) {
        return jdbc.sql("""
                SELECT 'ACCOUNT' AS kind, a.email AS subject, l.threshold::text AS detail, l.sent_at FROM llm_alert l
                JOIN app_user a ON a.id = l.user_id WHERE l.sent_at >= :from AND l.sent_at < :to
                UNION ALL
                SELECT kind, subject, NULL, sent_at FROM llm_ops_alert WHERE sent_at >= :from AND sent_at < :to
                ORDER BY sent_at DESC LIMIT 500""").param("from", ts(from)).param("to", ts(to)).query().listOfRows();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> events(Instant from, Instant to, String target) {
        return jdbc.sql("""
                SELECT e.id, e.created_at, a.email AS admin, e.target, e.action, e.detail::text AS detail
                FROM admin_event e LEFT JOIN app_user a ON a.id = e.admin_id
                WHERE e.created_at >= :from AND e.created_at < :to
                  AND (CAST(:target AS text) IS NULL OR e.target LIKE :target || '%')
                ORDER BY e.created_at DESC LIMIT 500""")
                .param("from", ts(from)).param("to", ts(to)).param("target", target).query().listOfRows();
    }

    private static long num(Map<String, Object> row, String key) {
        return n(row.get(key));
    }

    private static long n(Object v) {
        return v instanceof Number num ? num.longValue() : 0;
    }
}
