package fr.alex_app.api.llm.config;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.textArray;
import static fr.alex_app.api.common.Sql.ts;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import fr.alex_app.api.llm.config.LlmConfig.FxRate;
import fr.alex_app.api.llm.config.LlmConfig.KeyStrategy;
import fr.alex_app.api.llm.config.LlmConfig.Model;
import fr.alex_app.api.llm.config.LlmConfig.Plan;
import fr.alex_app.api.llm.config.LlmConfig.Provider;
import fr.alex_app.api.llm.config.LlmConfig.ProviderKey;
import fr.alex_app.api.llm.config.LlmConfig.Region;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** alex.llm_provider, llm_provider_key, llm_model, llm_plan, llm_fx_rate. */
@Repository
public class LlmConfigRepository {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public LlmConfigRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // --- providers

    public List<Provider> providers() {
        return jdbc.sql("SELECT * FROM llm_provider ORDER BY code").query(this::mapProvider).list();
    }

    public Optional<Provider> provider(UUID id) {
        return jdbc.sql("SELECT * FROM llm_provider WHERE id = :id").param("id", id).query(this::mapProvider).optional();
    }

    public UUID insertProvider(Provider p, Instant now) {
        return jdbc.sql("""
                INSERT INTO llm_provider (code, display_name, legal_entity, country, region, data_retention, dialect,
                    base_url, key_strategy, supports_stream_usage, price_currency, timeout_headers_seconds,
                    timeout_first_byte_seconds, timeout_idle_seconds, enabled, created_at, updated_at)
                VALUES (:code, :name, :legal, :country, :region, :retention, :dialect, :url, :strategy, :usage,
                    :currency, :th, :tf, :ti, false, :now, :now) RETURNING id""")
                .params(providerParams(p)).param("now", ts(now)).query(UUID.class).single();
    }

    public void updateProvider(Provider p, Instant now) {
        jdbc.sql("""
                UPDATE llm_provider SET display_name = :name, legal_entity = :legal, country = :country,
                    region = :region, data_retention = :retention, dialect = :dialect, base_url = :url, key_strategy = :strategy,
                    supports_stream_usage = :usage, price_currency = :currency, timeout_headers_seconds = :th,
                    timeout_first_byte_seconds = :tf, timeout_idle_seconds = :ti, enabled = :enabled,
                    updated_at = :now WHERE id = :id""")
                .params(providerParams(p)).param("enabled", p.enabled()).param("id", p.id())
                .param("now", ts(now)).update();
    }

    public void setStreamUsageSupport(UUID providerId, boolean supported) {
        jdbc.sql("UPDATE llm_provider SET supports_stream_usage = :s WHERE id = :id")
                .param("s", supported).param("id", providerId).update();
    }

    public boolean providerInUse(UUID id) {
        return jdbc.sql("SELECT count(*) FROM llm_model WHERE provider_id = :id").param("id", id)
                .query(Integer.class).single() > 0;
    }

    public void deleteProvider(UUID id) {
        jdbc.sql("DELETE FROM llm_provider WHERE id = :id").param("id", id).update();
    }

    private Map<String, Object> providerParams(Provider p) {
        Map<String, Object> m = new java.util.HashMap<>();
        m.put("code", p.code());
        m.put("name", p.displayName());
        m.put("legal", p.legalEntity());
        m.put("country", p.country());
        m.put("region", p.region().name());
        m.put("retention", p.dataRetention());
        m.put("dialect", p.dialect());
        m.put("url", p.baseUrl());
        m.put("strategy", p.keyStrategy().name());
        m.put("usage", p.supportsStreamUsage());
        m.put("currency", p.priceCurrency());
        m.put("th", p.timeoutHeadersSeconds());
        m.put("tf", p.timeoutFirstByteSeconds());
        m.put("ti", p.timeoutIdleSeconds());
        return m;
    }

    private Provider mapProvider(ResultSet rs, int n) throws SQLException {
        return new Provider(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("display_name"),
                rs.getString("legal_entity"), rs.getString("country"), Region.valueOf(rs.getString("region")),
                rs.getString("data_retention"), rs.getString("dialect"), rs.getString("base_url"),
                KeyStrategy.valueOf(rs.getString("key_strategy")), rs.getBoolean("supports_stream_usage"),
                rs.getString("price_currency"), rs.getInt("timeout_headers_seconds"),
                rs.getInt("timeout_first_byte_seconds"), rs.getInt("timeout_idle_seconds"), rs.getBoolean("enabled"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    // --- provider keys

    public List<ProviderKey> keys(UUID providerId) {
        return jdbc.sql("SELECT * FROM llm_provider_key WHERE provider_id = :p ORDER BY priority")
                .param("p", providerId).query(this::mapKey).list();
    }

    public Optional<ProviderKey> key(UUID providerId, UUID keyId) {
        return jdbc.sql("SELECT * FROM llm_provider_key WHERE provider_id = :p AND id = :id")
                .param("p", providerId).param("id", keyId).query(this::mapKey).optional();
    }

    public byte[] keySecret(UUID keyId) {
        return jdbc.sql("SELECT secret_ciphertext FROM llm_provider_key WHERE id = :id").param("id", keyId)
                .query((rs, n) -> rs.getBytes(1)).single();
    }

    public int activeKeyCount(UUID providerId) {
        return jdbc.sql("SELECT count(*) FROM llm_provider_key WHERE provider_id = :p AND enabled")
                .param("p", providerId).query(Integer.class).single();
    }

    /** Ranks are unique per provider (deferred constraint, so reordering works): checked up front. */
    public boolean keyPriorityTaken(UUID providerId, int priority, UUID except) {
        return jdbc.sql("""
                SELECT count(*) FROM llm_provider_key WHERE provider_id = :p AND priority = :priority
                AND (CAST(:except AS uuid) IS NULL OR id <> :except)""")
                .param("p", providerId).param("priority", priority).param("except", except)
                .query(Integer.class).single() > 0;
    }

    public boolean modelPriorityTaken(int priority) {
        return jdbc.sql("SELECT count(*) FROM llm_model WHERE priority = :p").param("p", priority)
                .query(Integer.class).single() > 0;
    }

    public int nextKeyPriority(UUID providerId) {
        return jdbc.sql("SELECT COALESCE(max(priority), 0) + 1 FROM llm_provider_key WHERE provider_id = :p")
                .param("p", providerId).query(Integer.class).single();
    }

    public void insertKey(UUID id, UUID providerId, String label, int priority, byte[] secret, String kid,
            String last4, Integer rpmLimit, Instant now) {
        jdbc.sql("""
                INSERT INTO llm_provider_key (id, provider_id, label, priority, secret_ciphertext, secret_kid,
                    secret_last4, rpm_limit, created_at)
                VALUES (:id, :p, :label, :priority, :secret, :kid, :last4, :rpm, :now)""")
                .param("id", id).param("p", providerId).param("label", label).param("priority", priority)
                .param("secret", secret).param("kid", kid).param("last4", last4).param("rpm", rpmLimit)
                .param("now", ts(now)).update();
    }

    public void updateKey(UUID keyId, String label, int priority, Integer rpmLimit, boolean enabled) {
        jdbc.sql("""
                UPDATE llm_provider_key SET label = :label, priority = :priority, rpm_limit = :rpm, enabled = :enabled
                WHERE id = :id""")
                .param("id", keyId).param("label", label).param("priority", priority).param("rpm", rpmLimit)
                .param("enabled", enabled).update();
    }

    public void replaceKeySecret(UUID keyId, byte[] secret, String kid, String last4, Instant now) {
        jdbc.sql("""
                UPDATE llm_provider_key SET secret_ciphertext = :secret, secret_kid = :kid, secret_last4 = :last4,
                    rotated_at = :now, last_failure_at = NULL, last_failure_code = NULL WHERE id = :id""")
                .param("id", keyId).param("secret", secret).param("kid", kid).param("last4", last4)
                .param("now", ts(now)).update();
    }

    public void recordKeyUse(UUID keyId, Instant now) {
        jdbc.sql("UPDATE llm_provider_key SET last_used_at = :now WHERE id = :id AND (last_used_at IS NULL OR last_used_at < :min)")
                .param("id", keyId).param("now", ts(now)).param("min", ts(now.minusSeconds(60))).update();
    }

    public void recordKeyFailure(UUID keyId, String code, Instant now) {
        jdbc.sql("UPDATE llm_provider_key SET last_failure_at = :now, last_failure_code = :code WHERE id = :id")
                .param("id", keyId).param("code", code).param("now", ts(now)).update();
    }

    public void deleteKey(UUID keyId) {
        jdbc.sql("DELETE FROM llm_provider_key WHERE id = :id").param("id", keyId).update();
    }

    private ProviderKey mapKey(ResultSet rs, int n) throws SQLException {
        return new ProviderKey(rs.getObject("id", UUID.class), rs.getObject("provider_id", UUID.class),
                rs.getString("label"), rs.getInt("priority"), rs.getString("secret_last4"),
                (Integer) rs.getObject("rpm_limit"), rs.getBoolean("enabled"), instant(rs, "created_at"),
                instant(rs, "rotated_at"), instant(rs, "last_used_at"), instant(rs, "last_failure_at"),
                rs.getString("last_failure_code"));
    }

    // --- routes (models)

    public List<Model> models() {
        return jdbc.sql("SELECT * FROM llm_model ORDER BY priority").query(this::mapModel).list();
    }

    public Optional<Model> model(UUID id) {
        return jdbc.sql("SELECT * FROM llm_model WHERE id = :id").param("id", id).query(this::mapModel).optional();
    }

    public Optional<Model> modelByRoute(String routeId) {
        return jdbc.sql("SELECT * FROM llm_model WHERE route_id = :r").param("r", routeId).query(this::mapModel)
                .optional();
    }

    public int nextModelPriority() {
        return jdbc.sql("SELECT COALESCE(max(priority), 0) + 1 FROM llm_model").query(Integer.class).single();
    }

    public UUID insertModel(Model m, Instant now) {
        return jdbc.sql("""
                INSERT INTO llm_model (route_id, display_name, description, provider_id, upstream_model,
                    recommended_reasoning_effort, allowed_reasoning_efforts, max_output_tokens, context_window,
                    extra_params, cost_input, cost_cached_input, cost_output, margin_bp, min_charge_micro_eur,
                    allowed_plans, priority, failover_target, enabled, created_at, updated_at)
                VALUES (:route, :name, :description, :provider, :upstream, :recommended, CAST(:allowed AS text[]),
                    :maxOut, :context, CAST(:extra AS jsonb), :ci, :cc, :co, :margin, :minCharge,
                    CAST(:plans AS text[]), :priority, :failover, :enabled, :now, :now) RETURNING id""")
                .params(modelParams(m)).param("now", ts(now)).query(UUID.class).single();
    }

    public void updateModel(Model m, Instant now) {
        jdbc.sql("""
                UPDATE llm_model SET display_name = :name, description = :description, provider_id = :provider,
                    upstream_model = :upstream, recommended_reasoning_effort = :recommended,
                    allowed_reasoning_efforts = CAST(:allowed AS text[]), max_output_tokens = :maxOut,
                    context_window = :context, extra_params = CAST(:extra AS jsonb), cost_input = :ci,
                    cost_cached_input = :cc, cost_output = :co, margin_bp = :margin, min_charge_micro_eur = :minCharge,
                    allowed_plans = CAST(:plans AS text[]), failover_target = :failover, enabled = :enabled,
                    updated_at = :now WHERE id = :id""")
                .params(modelParams(m)).param("id", m.id()).param("now", ts(now)).update();
    }

    public void setPriority(UUID id, int priority) {
        jdbc.sql("UPDATE llm_model SET priority = :p WHERE id = :id").param("p", priority).param("id", id).update();
    }

    public int setMargin(int marginBp, UUID providerId, Instant now) {
        return jdbc.sql("""
                UPDATE llm_model SET margin_bp = :m, updated_at = :now
                WHERE CAST(:provider AS uuid) IS NULL OR provider_id = :provider""")
                .param("m", marginBp).param("provider", providerId).param("now", ts(now)).update();
    }

    public boolean modelUsed(UUID id) {
        Boolean table = jdbc.sql("SELECT to_regclass('llm_usage') IS NOT NULL").query(Boolean.class).single();
        if (!Boolean.TRUE.equals(table)) {
            return false;
        }
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM llm_usage WHERE model_id = :id)").param("id", id)
                .query(Boolean.class).single();
    }

    public void deleteModel(UUID id) {
        jdbc.sql("DELETE FROM llm_model WHERE id = :id").param("id", id).update();
    }

    private Map<String, Object> modelParams(Model m) {
        Map<String, Object> p = new java.util.HashMap<>();
        p.put("route", m.routeId());
        p.put("name", m.displayName());
        p.put("description", m.description());
        p.put("provider", m.providerId());
        p.put("upstream", m.upstreamModel());
        p.put("recommended", m.recommendedReasoningEffort());
        p.put("allowed", pgArray(m.allowedReasoningEfforts()));
        p.put("maxOut", m.maxOutputTokens());
        p.put("context", m.contextWindow());
        p.put("extra", json.writeValueAsString(m.extraParams()));
        p.put("ci", m.costInput());
        p.put("cc", m.costCachedInput());
        p.put("co", m.costOutput());
        p.put("margin", m.marginBp());
        p.put("minCharge", m.minChargeMicroEur());
        p.put("plans", pgArray(m.allowedPlans()));
        p.put("priority", m.priority());
        p.put("failover", m.failoverTarget());
        p.put("enabled", m.enabled());
        return p;
    }

    private Model mapModel(ResultSet rs, int n) throws SQLException {
        return new Model(rs.getObject("id", UUID.class), rs.getString("route_id"), rs.getString("display_name"),
                rs.getString("description"), rs.getObject("provider_id", UUID.class), rs.getString("upstream_model"),
                rs.getString("recommended_reasoning_effort"), textArray(rs, "allowed_reasoning_efforts"),
                rs.getInt("max_output_tokens"), rs.getInt("context_window"),
                json.readValue(rs.getString("extra_params"), MAP), rs.getLong("cost_input"),
                rs.getLong("cost_cached_input"), rs.getLong("cost_output"), rs.getInt("margin_bp"),
                rs.getLong("min_charge_micro_eur"), textArray(rs, "allowed_plans"), rs.getInt("priority"),
                rs.getBoolean("failover_target"), rs.getBoolean("enabled"), instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    // --- plans

    public List<Plan> plans() {
        return jdbc.sql("SELECT * FROM llm_plan ORDER BY code").query(this::mapPlan).list();
    }

    public Optional<Plan> plan(UUID id) {
        return jdbc.sql("SELECT * FROM llm_plan WHERE id = :id").param("id", id).query(this::mapPlan).optional();
    }

    public Optional<Plan> planByCode(String code) {
        return jdbc.sql("SELECT * FROM llm_plan WHERE code = :c").param("c", code).query(this::mapPlan).optional();
    }

    public UUID insertPlan(Plan p, Instant now) {
        return jdbc.sql("""
                INSERT INTO llm_plan (code, display_name, monthly_budget_micro_eur, price_factor_bp, requests_per_minute,
                    concurrent_streams, max_request_bytes, eu_only, alert_thresholds, created_at, updated_at)
                VALUES (:code, :name, :budget, :factor, :rpm, :streams, :bytes, :eu, CAST(:alerts AS integer[]), :now, :now)
                RETURNING id""")
                .params(planParams(p)).param("now", ts(now)).query(UUID.class).single();
    }

    public void updatePlan(Plan p, Instant now) {
        jdbc.sql("""
                UPDATE llm_plan SET display_name = :name, monthly_budget_micro_eur = :budget, price_factor_bp = :factor,
                    requests_per_minute = :rpm, concurrent_streams = :streams, max_request_bytes = :bytes, eu_only = :eu,
                    alert_thresholds = CAST(:alerts AS integer[]), updated_at = :now WHERE id = :id""")
                .params(planParams(p)).param("id", p.id()).param("now", ts(now)).update();
    }

    public void deletePlan(UUID id) {
        jdbc.sql("DELETE FROM llm_plan WHERE id = :id").param("id", id).update();
    }

    private Map<String, Object> planParams(Plan p) {
        Map<String, Object> m = new java.util.HashMap<>();
        m.put("code", p.code());
        m.put("name", p.displayName());
        m.put("budget", p.monthlyBudgetMicroEur());
        m.put("factor", p.priceFactorBp());
        m.put("rpm", p.requestsPerMinute());
        m.put("streams", p.concurrentStreams());
        m.put("bytes", p.maxRequestBytes());
        m.put("eu", p.euOnly());
        m.put("alerts", "{" + String.join(",", p.alertThresholds().stream().map(String::valueOf).toList()) + "}");
        return m;
    }

    private Plan mapPlan(ResultSet rs, int n) throws SQLException {
        Array a = rs.getArray("alert_thresholds");
        List<Integer> alerts = List.of((Integer[]) a.getArray());
        return new Plan(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("display_name"),
                rs.getLong("monthly_budget_micro_eur"), rs.getInt("price_factor_bp"), rs.getInt("requests_per_minute"),
                rs.getInt("concurrent_streams"), rs.getInt("max_request_bytes"), rs.getBoolean("eu_only"), alerts,
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    // --- exchange rates

    public List<FxRate> fxRates() {
        return jdbc.sql("SELECT * FROM llm_fx_rate ORDER BY currency, valid_from DESC")
                .query((rs, n) -> new FxRate(rs.getString("currency"), instant(rs, "valid_from"),
                        rs.getLong("eur_per_unit_micro"), rs.getObject("created_by", UUID.class),
                        instant(rs, "created_at")))
                .list();
    }

    /** micro-EUR per unit of `currency` in force at `at` (EUR: 1 000 000). */
    public Optional<Long> fxRate(String currency, Instant at) {
        if ("EUR".equals(currency)) {
            return Optional.of(1_000_000L);
        }
        return jdbc.sql("""
                SELECT eur_per_unit_micro FROM llm_fx_rate WHERE currency = :c AND valid_from <= :at
                ORDER BY valid_from DESC LIMIT 1""")
                .param("c", currency).param("at", ts(at)).query(Long.class).optional();
    }

    public void insertFxRate(String currency, Instant validFrom, long rate, UUID admin, Instant now) {
        jdbc.sql("""
                INSERT INTO llm_fx_rate (currency, valid_from, eur_per_unit_micro, created_by, created_at)
                VALUES (:c, :from, :rate, :admin, :now)""")
                .param("c", currency).param("from", ts(validFrom)).param("rate", rate).param("admin", admin)
                .param("now", ts(now)).update();
    }

    private static String pgArray(List<String> values) {
        return "{" + String.join(",", values.stream().map(v -> "\"" + v.replace("\"", "") + "\"").toList()) + "}";
    }
}
