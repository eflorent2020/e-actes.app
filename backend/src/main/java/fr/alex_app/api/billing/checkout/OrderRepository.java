package fr.alex_app.api.billing.checkout;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import fr.alex_app.api.billing.BillingProperties;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** billing_order (CONCEPTION-facturation.md §F5): product, price, VAT and buyer frozen at creation. */
@Repository
public class OrderRepository {

    public enum Status {
        CREATED, PENDING_PAYMENT, PAID, FAILED, EXPIRED, PARTIALLY_REFUNDED, REFUNDED, DISPUTED
    }

    public record Order(UUID id, UUID userId, UUID productId, UUID priceId, String provider, Status status,
            int amountHtCents, int vatCents, int totalCents, String currency, Map<String, Object> productSnapshot,
            Map<String, Object> buyerSnapshot, String externalCheckoutId, String externalPaymentId,
            Instant checkoutExpiresAt, int refundedCents, boolean refundForce, Instant createdAt, Instant paidAt) {

        /** Bought on the live channel (else on the test one, by a billing tester). */
        public boolean livemode() {
            return !BillingProperties.testCode(provider);
        }
    }

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public OrderRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public UUID insert(UUID userId, UUID productId, UUID priceId, String provider, int ht, int vat,
            Map<String, Object> product, Map<String, Object> buyer, Instant now) {
        return jdbc.sql("""
                INSERT INTO billing_order (user_id, product_id, price_id, provider, status, amount_ht_cents, vat_cents,
                    total_cents, product_snapshot, buyer_snapshot, created_at, updated_at)
                VALUES (:user, :product, :price, :provider, 'CREATED', :ht, :vat, :total, CAST(:ps AS jsonb),
                    CAST(:bs AS jsonb), :now, :now) RETURNING id""")
                .param("user", userId).param("product", productId).param("price", priceId).param("provider", provider)
                .param("ht", ht).param("vat", vat).param("total", ht + vat).param("ps", json.writeValueAsString(product))
                .param("bs", json.writeValueAsString(buyer)).param("now", ts(now)).query(UUID.class).single();
    }

    public void checkoutOpened(UUID id, String checkoutId, Instant expiresAt, Instant now) {
        jdbc.sql("""
                UPDATE billing_order SET status = 'PENDING_PAYMENT', external_checkout_id = :c, checkout_expires_at = :e,
                    updated_at = :now WHERE id = :id AND status = 'CREATED'""")
                .param("id", id).param("c", checkoutId).param("e", ts(expiresAt)).param("now", ts(now)).update();
    }

    public Optional<Order> find(UUID id) {
        return jdbc.sql("SELECT * FROM billing_order WHERE id = :id").param("id", id).query(this::map).optional();
    }

    public Optional<Order> lock(UUID id) {
        return jdbc.sql("SELECT * FROM billing_order WHERE id = :id FOR UPDATE").param("id", id).query(this::map).optional();
    }

    public Optional<Order> lockByCheckout(String checkoutId) {
        return jdbc.sql("SELECT * FROM billing_order WHERE external_checkout_id = :c FOR UPDATE").param("c", checkoutId)
                .query(this::map).optional();
    }

    public Optional<Order> lockByPayment(String paymentId) {
        return jdbc.sql("SELECT * FROM billing_order WHERE external_payment_id = :p FOR UPDATE").param("p", paymentId)
                .query(this::map).optional();
    }

    /** The paid orders of the test channel whose rights may still run (purge of the test data). */
    public List<Order> paidTest() {
        return jdbc.sql("SELECT * FROM billing_order WHERE NOT livemode AND status IN ('PAID', 'PARTIALLY_REFUNDED', 'DISPUTED')")
                .query(this::map).list();
    }

    public List<Order> forUser(UUID userId) {
        return jdbc.sql("SELECT * FROM billing_order WHERE user_id = :u ORDER BY created_at DESC LIMIT 200")
                .param("u", userId).query(this::map).list();
    }

    public int pending(UUID userId) {
        return jdbc.sql("""
                SELECT count(*) FROM billing_order WHERE user_id = :u AND status IN ('CREATED', 'PENDING_PAYMENT')""")
                .param("u", userId).query(Integer.class).single();
    }

    public List<Order> search(String status, Instant from, Instant to, UUID userId) {
        return jdbc.sql("""
                SELECT * FROM billing_order WHERE created_at >= :from AND created_at < :to
                  AND (CAST(:s AS text) IS NULL OR status = :s) AND (CAST(:u AS uuid) IS NULL OR user_id = :u)
                ORDER BY created_at DESC LIMIT 1000""")
                .param("s", status).param("from", ts(from)).param("to", ts(to)).param("u", userId)
                .query(this::map).list();
    }

    public void paid(UUID id, String paymentId, Instant now) {
        jdbc.sql("""
                UPDATE billing_order SET status = 'PAID', external_payment_id = :p, paid_at = :now, updated_at = :now
                WHERE id = :id""").param("id", id).param("p", paymentId).param("now", ts(now)).update();
    }

    public void status(UUID id, Status status, Instant now) {
        jdbc.sql("UPDATE billing_order SET status = :s, updated_at = :now WHERE id = :id")
                .param("id", id).param("s", status.name()).param("now", ts(now)).update();
    }

    public void refunded(UUID id, int refundedCents, Status status, Instant now) {
        jdbc.sql("""
                UPDATE billing_order SET refunded_cents = :r, status = :s, refund_force = false, updated_at = :now
                WHERE id = :id""")
                .param("id", id).param("r", refundedCents).param("s", status.name()).param("now", ts(now)).update();
    }

    public void refundForce(UUID id, boolean force) {
        jdbc.sql("UPDATE billing_order SET refund_force = :f WHERE id = :id").param("id", id).param("f", force).update();
    }

    /** Checkouts abandoned past their expiry (the provider's own expiry event may never come). */
    public int expire(Instant now) {
        return jdbc.sql("""
                UPDATE billing_order SET status = 'EXPIRED', updated_at = :now
                WHERE status IN ('CREATED', 'PENDING_PAYMENT') AND checkout_expires_at < :now - interval '1 hour'""")
                .param("now", ts(now)).update();
    }

    private Order map(ResultSet rs, int n) throws SQLException {
        return new Order(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                rs.getObject("product_id", UUID.class), rs.getObject("price_id", UUID.class), rs.getString("provider"),
                Status.valueOf(rs.getString("status")), rs.getInt("amount_ht_cents"), rs.getInt("vat_cents"),
                rs.getInt("total_cents"), rs.getString("currency"), json.readValue(rs.getString("product_snapshot"), MAP),
                json.readValue(rs.getString("buyer_snapshot"), MAP), rs.getString("external_checkout_id"),
                rs.getString("external_payment_id"), instant(rs, "checkout_expires_at"), rs.getInt("refunded_cents"),
                rs.getBoolean("refund_force"), instant(rs, "created_at"), instant(rs, "paid_at"));
    }
}
