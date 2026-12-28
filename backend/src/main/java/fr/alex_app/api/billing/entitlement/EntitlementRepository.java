package fr.alex_app.api.billing.entitlement;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** alex.entitlement and alex.managed_role. */
@Repository
public class EntitlementRepository {

    private static final String SELECT = """
            SELECT e.*, p.code AS product_code FROM entitlement e JOIN billing_product p ON p.id = e.product_id \n""";

    private final JdbcClient jdbc;

    public EntitlementRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Managed role → what its removal does (KEEP_DEVICES, REVOKE_DEVICES). */
    public Map<String, String> managedRoles() {
        return jdbc.sql("SELECT role, on_removal FROM managed_role")
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getString(2))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public List<Entitlement> forUser(UUID userId) {
        return jdbc.sql(SELECT + " WHERE e.user_id = :user ORDER BY e.valid_from DESC").param("user", userId)
                .query(this::map).list();
    }

    public Optional<Entitlement> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE e.id = :id").param("id", id).query(this::map).optional();
    }

    public List<Entitlement> group(UUID grantGroup) {
        return jdbc.sql(SELECT + " WHERE e.grant_group = :g").param("g", grantGroup).query(this::map).list();
    }

    /** Live rights of a product (admin grants listed by product, e.g. the AI given away). */
    public List<Entitlement> liveOfProduct(String productCode, Instant now) {
        return jdbc.sql(SELECT + """
                 WHERE p.code = :code AND e.ended_at IS NULL AND e.valid_from <= :now
                 AND (e.valid_until IS NULL OR e.valid_until > :now) ORDER BY e.valid_from DESC""")
                .param("code", productCode).param("now", ts(now)).query(this::map).list();
    }

    public List<Entitlement> liveOfSubscription(UUID subscriptionId, Instant now) {
        return jdbc.sql(SELECT + """
                 WHERE e.subscription_id = :s AND e.ended_at IS NULL AND (e.valid_until IS NULL OR e.valid_until > :now)""")
                .param("s", subscriptionId).param("now", ts(now)).query(this::map).list();
    }

    public List<String> liveRoles(UUID userId, Instant now) {
        return jdbc.sql("""
                SELECT DISTINCT role FROM entitlement WHERE user_id = :user AND ended_at IS NULL
                AND valid_from <= :now AND (valid_until IS NULL OR valid_until > :now)""")
                .param("user", userId).param("now", ts(now)).query(String.class).list();
    }

    public UUID insert(UUID userId, String role, UUID productId, Entitlement.Source source, UUID subscriptionId,
            Instant validFrom, Instant validUntil, UUID grantedBy, String reason, UUID grantGroup) {
        return jdbc.sql("""
                INSERT INTO entitlement (user_id, role, product_id, source, subscription_id, valid_from, valid_until,
                    granted_by, reason, grant_group)
                VALUES (:user, :role, :product, :source, :sub, :from, :until, :by, :reason, :group) RETURNING id""")
                .param("user", userId).param("role", role).param("product", productId).param("source", source.name())
                .param("sub", subscriptionId).param("from", ts(validFrom)).param("until", ts(validUntil))
                .param("by", grantedBy).param("reason", reason).param("group", grantGroup)
                .query(UUID.class).single();
    }

    public void endGroup(UUID grantGroup, Instant now) {
        jdbc.sql("UPDATE entitlement SET ended_at = :now WHERE grant_group = :g AND ended_at IS NULL")
                .param("g", grantGroup).param("now", ts(now)).update();
    }

    public void setValidUntil(UUID grantGroup, Instant until) {
        jdbc.sql("UPDATE entitlement SET valid_until = :until WHERE grant_group = :g AND ended_at IS NULL")
                .param("g", grantGroup).param("until", ts(until)).update();
    }

    /** Rights whose end date passed but are not closed yet: (user, group). */
    public List<Map.Entry<UUID, UUID>> due(Instant now) {
        return jdbc.sql("""
                SELECT DISTINCT user_id, grant_group FROM entitlement
                WHERE ended_at IS NULL AND valid_until IS NOT NULL AND valid_until <= :now""")
                .param("now", ts(now))
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class))).list();
    }

    private Entitlement map(ResultSet rs, int n) throws SQLException {
        return new Entitlement(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                rs.getString("role"), rs.getObject("product_id", UUID.class), rs.getString("product_code"),
                Entitlement.Source.valueOf(rs.getString("source")), rs.getObject("subscription_id", UUID.class),
                instant(rs, "valid_from"), instant(rs, "valid_until"), instant(rs, "ended_at"),
                rs.getObject("granted_by", UUID.class), rs.getString("reason"), rs.getObject("grant_group", UUID.class));
    }
}
