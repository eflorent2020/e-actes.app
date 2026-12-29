package fr.alex_app.api.billing.catalog;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.textArray;
import static fr.alex_app.api.common.Sql.ts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** alex.billing_product and alex.billing_price. */
@Repository
public class ProductRepository {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public ProductRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public List<BillingProduct> products() {
        return jdbc.sql("SELECT * FROM billing_product ORDER BY sort_order, code").query(this::mapProduct).list();
    }

    public Optional<BillingProduct> product(UUID id) {
        return jdbc.sql("SELECT * FROM billing_product WHERE id = :id").param("id", id).query(this::mapProduct).optional();
    }

    public Optional<BillingProduct> productByCode(String code) {
        return jdbc.sql("SELECT * FROM billing_product WHERE code = :c").param("c", code).query(this::mapProduct)
                .optional();
    }

    public UUID insert(BillingProduct p, Instant now) {
        return jdbc.sql("""
                INSERT INTO billing_product (code, display_name, description, features, kind, family, tier, fulfillments,
                    grants_roles, config, eligible_roles, purchasable, active, sort_order, created_at, updated_at)
                VALUES (:code, :name, :description, CAST(:features AS text[]), :kind, :family, :tier, CAST(:fulfillments AS text[]),
                    CAST(:grants AS text[]), CAST(:config AS jsonb), CAST(:eligible AS text[]), :purchasable, :active,
                    :sort, :now, :now) RETURNING id""")
                .params(params(p)).param("now", ts(now)).query(UUID.class).single();
    }

    public void update(BillingProduct p, Instant now) {
        jdbc.sql("""
                UPDATE billing_product SET display_name = :name, description = :description,
                    features = CAST(:features AS text[]), family = :family,
                    tier = :tier, fulfillments = CAST(:fulfillments AS text[]), grants_roles = CAST(:grants AS text[]),
                    config = CAST(:config AS jsonb), eligible_roles = CAST(:eligible AS text[]),
                    purchasable = :purchasable, active = :active, sort_order = :sort, updated_at = :now
                WHERE id = :id""")
                .params(params(p)).param("id", p.id()).param("now", ts(now)).update();
    }

    public List<BillingPrice> prices(UUID productId) {
        return jdbc.sql("SELECT * FROM billing_price WHERE product_id = :p ORDER BY created_at DESC")
                .param("p", productId).query(this::mapPrice).list();
    }

    public Optional<BillingPrice> price(UUID priceId) {
        return jdbc.sql("SELECT * FROM billing_price WHERE id = :id").param("id", priceId).query(this::mapPrice).optional();
    }

    public List<BillingPrice> activePrices() {
        return jdbc.sql("SELECT * FROM billing_price WHERE active").query(this::mapPrice).list();
    }

    public UUID insertPrice(BillingPrice p, Instant now) {
        return jdbc.sql("""
                INSERT INTO billing_price (product_id, amount_ht_cents, vat_rate_bp, currency, billing_interval,
                    external_price_ref, external_price_ref_test, trial_days, trial_requires_payment_method, active,
                    created_at)
                VALUES (:product, :amount, :vat, 'EUR', :interval, :ref, :refTest, :trial, :card, false, :now)
                RETURNING id""")
                .param("product", p.productId()).param("amount", p.amountHtCents()).param("vat", p.vatRateBp())
                .param("interval", p.billingInterval().name()).param("ref", p.externalPriceRef())
                .param("refTest", p.externalPriceRefTest())
                .param("trial", p.trialDays()).param("card", p.trialRequiresPaymentMethod()).param("now", ts(now))
                .query(UUID.class).single();
    }

    /** Activating a price deactivates the other active price of the same product and interval. */
    public void setPriceActive(BillingPrice p, boolean active) {
        if (active) {
            jdbc.sql("""
                    UPDATE billing_price SET active = false
                    WHERE product_id = :product AND billing_interval = :interval AND id <> :id""")
                    .param("product", p.productId()).param("interval", p.billingInterval().name()).param("id", p.id())
                    .update();
        }
        jdbc.sql("UPDATE billing_price SET active = :a WHERE id = :id").param("a", active).param("id", p.id()).update();
    }

    /** The provider's price of this price on the live channel, or on the test channel. */
    public void setExternalRef(UUID priceId, String ref, boolean live) {
        jdbc.sql("UPDATE billing_price SET " + (live ? "external_price_ref" : "external_price_ref_test")
                + " = :r WHERE id = :id").param("r", ref).param("id", priceId).update();
    }

    public List<BillingPrice> allPrices() {
        return jdbc.sql("SELECT * FROM billing_price ORDER BY created_at").query(this::mapPrice).list();
    }

    private Map<String, Object> params(BillingProduct p) {
        Map<String, Object> m = new HashMap<>();
        m.put("code", p.code());
        m.put("name", p.displayName());
        m.put("description", p.description());
        m.put("features", array(p.features()));
        m.put("kind", p.kind().name());
        m.put("family", p.family());
        m.put("tier", p.tier());
        m.put("fulfillments", array(p.fulfillments()));
        m.put("grants", array(p.grantsRoles()));
        m.put("config", json.writeValueAsString(p.config()));
        m.put("eligible", array(p.eligibleRoles()));
        m.put("purchasable", p.purchasable());
        m.put("active", p.active());
        m.put("sort", p.sortOrder());
        return m;
    }

    private BillingProduct mapProduct(ResultSet rs, int n) throws SQLException {
        return new BillingProduct(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("display_name"),
                rs.getString("description"), textArray(rs, "features"), BillingProduct.Kind.valueOf(rs.getString("kind")), rs.getString("family"),
                rs.getInt("tier"), textArray(rs, "fulfillments"), textArray(rs, "grants_roles"),
                json.readValue(rs.getString("config"), MAP), textArray(rs, "eligible_roles"),
                rs.getBoolean("purchasable"), rs.getBoolean("active"), rs.getInt("sort_order"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private BillingPrice mapPrice(ResultSet rs, int n) throws SQLException {
        return new BillingPrice(rs.getObject("id", UUID.class), rs.getObject("product_id", UUID.class),
                rs.getInt("amount_ht_cents"), rs.getInt("vat_rate_bp"), rs.getString("currency"),
                BillingPrice.Interval.valueOf(rs.getString("billing_interval")), rs.getString("external_price_ref"),
                rs.getString("external_price_ref_test"),
                rs.getInt("trial_days"), rs.getBoolean("trial_requires_payment_method"), rs.getBoolean("active"),
                instant(rs, "created_at"));
    }

    private static String array(List<String> values) {
        return "{" + String.join(",", values.stream().map(v -> "\"" + v.replace("\"", "") + "\"").toList()) + "}";
    }
}
