package fr.alex_app.api.llm.credits;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The AI credits wallet (CONCEPTION-model-router.md §20.3): dated lots, an aggregate locked by the reservations
 * (always after the period: no deadlock), and the append-only ledger. Every change is a movement; the lots'
 * remainders and the wallet follow it in the same transaction. Consumption takes the lots by expiry date, never a
 * frozen or expired one. Callers hold the transaction.
 */
@Component
public class Wallet {

    public enum Source {
        PURCHASE, ADMIN_GRANT, COMPENSATION
    }

    public record State(long available, long reserved) {
    }

    public record Lot(UUID id, UUID userId, String source, UUID orderId, long credits, long remaining, boolean frozen,
            Instant expiresAt, Instant createdAt, String reason) {
    }

    private final JdbcClient jdbc;
    private final java.time.Clock clock;

    public Wallet(JdbcClient jdbc, java.time.Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** The wallet row, locked (created empty when missing). */
    public State lock(UUID user) {
        jdbc.sql("INSERT INTO llm_wallet (user_id) VALUES (:u) ON CONFLICT DO NOTHING").param("u", user).update();
        return jdbc.sql("SELECT available_micro_eur, reserved_micro_eur FROM llm_wallet WHERE user_id = :u FOR UPDATE")
                .param("u", user).query((rs, n) -> new State(rs.getLong(1), rs.getLong(2))).single();
    }

    /** What may be consumed now: unfrozen, unexpired lots, never beyond the balance (a debt is repaid first). */
    public long spendable(UUID user, State state, Instant now) {
        long lots = jdbc.sql("""
                SELECT COALESCE(sum(remaining_micro_eur), 0) FROM llm_credit_lot
                WHERE user_id = :u AND NOT frozen AND expires_at > :now AND remaining_micro_eur > 0""")
                .param("u", user).param("now", ts(now)).query(Long.class).single();
        return Math.max(0, Math.min(lots, state.available()) - state.reserved());
    }

    /** The balance for display (no lock): available, reserved, spendable now, next expiry. */
    public Map<String, Object> view(UUID user) {
        Instant now = clock.instant();
        State state = jdbc.sql("SELECT available_micro_eur, reserved_micro_eur FROM llm_wallet WHERE user_id = :u")
                .param("u", user).query((rs, n) -> new State(rs.getLong(1), rs.getLong(2))).optional()
                .orElse(new State(0, 0));
        Instant next = jdbc.sql("""
                SELECT min(expires_at) FROM llm_credit_lot WHERE user_id = :u AND remaining_micro_eur > 0 AND expires_at > :now""")
                .param("u", user).param("now", ts(now)).query((rs, n) -> instant(rs, "min")).list().getFirst();
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("available_micro_eur", state.available());
        out.put("reserved_micro_eur", state.reserved());
        out.put("spendable_micro_eur", spendable(user, state, now));
        out.put("next_expiry", next == null ? null : next.toString());
        return out;
    }

    public void reserve(UUID user, long amount) {
        if (amount > 0) {
            jdbc.sql("UPDATE llm_wallet SET reserved_micro_eur = reserved_micro_eur + :a, updated_at = now() WHERE user_id = :u")
                    .param("a", amount).param("u", user).update();
        }
    }

    public void release(UUID user, long amount) {
        if (amount > 0) {
            jdbc.sql("""
                    UPDATE llm_wallet SET reserved_micro_eur = GREATEST(reserved_micro_eur - :a, 0), updated_at = now()
                    WHERE user_id = :u""").param("a", amount).param("u", user).update();
        }
    }

    /** A new lot and its GRANT. */
    public UUID grant(UUID user, Source source, long credits, Instant expiresAt, UUID orderId, UUID actor, String reason) {
        lock(user);
        UUID lot = jdbc.sql("""
                INSERT INTO llm_credit_lot (user_id, source, order_id, credits_micro_eur, remaining_micro_eur, expires_at,
                    created_by, reason)
                VALUES (:u, :s, :o, :c, :c, :e, :a, :r) ON CONFLICT (order_id) DO NOTHING RETURNING id""")
                .param("u", user).param("s", source.name()).param("o", orderId).param("c", credits)
                .param("e", ts(expiresAt)).param("a", actor).param("r", reason).query(UUID.class).optional().orElse(null);
        if (lot == null) {
            return null; // this order's lot exists already
        }
        movement(user, lot, "GRANT", credits, null, orderId, actor, reason);
        return lot;
    }

    /** Consumes up to `amount` from the lots by expiry; returns what was taken. */
    public long consume(UUID user, long amount, UUID usageId, Instant now) {
        if (amount <= 0) {
            return 0;
        }
        long taken = 0;
        for (Lot l : spendableLots(user, now)) {
            long t = Math.min(amount - taken, l.remaining());
            if (t <= 0) {
                break;
            }
            take(l.id(), t);
            movement(user, l.id(), "CONSUME", -t, usageId, null, null, null);
            taken += t;
        }
        return taken;
    }

    /** Takes up to `amount` from one lot (EXPIRE, REFUND, DISPUTE_LOST, ADJUST); returns what was taken. */
    public long takeFromLot(UUID lotId, long amount, String kind, UUID orderId, UUID actor, String reason) {
        UUID owner = jdbc.sql("SELECT user_id FROM llm_credit_lot WHERE id = :id").param("id", lotId)
                .query(UUID.class).single();
        lock(owner); // the wallet before the lot, as the settlement does
        Lot l = lockLot(lotId);
        long t = Math.min(amount, l.remaining());
        if (t > 0) {
            take(l.id(), t);
            movement(l.userId(), l.id(), kind, -t, null, orderId, actor, reason);
        }
        return t;
    }

    /** A movement attached to no lot (a refund forced beyond what remained, an adjustment): the wallet goes negative. */
    public void debt(UUID user, long amount, String kind, UUID orderId, UUID actor, String reason) {
        if (amount != 0) {
            lock(user);
            movement(user, null, kind, amount, null, orderId, actor, reason);
        }
    }

    public void freeze(UUID lotId, boolean frozen) {
        jdbc.sql("UPDATE llm_credit_lot SET frozen = :f WHERE id = :id").param("f", frozen).param("id", lotId).update();
    }

    public Lot lockLot(UUID lotId) {
        return jdbc.sql("SELECT * FROM llm_credit_lot WHERE id = :id FOR UPDATE").param("id", lotId).query(this::lot).single();
    }

    public java.util.Optional<Lot> lotOfOrder(UUID orderId) {
        return jdbc.sql("SELECT * FROM llm_credit_lot WHERE order_id = :o").param("o", orderId).query(this::lot).optional();
    }

    public List<Lot> spendableLots(UUID user, Instant now) {
        return jdbc.sql("""
                SELECT * FROM llm_credit_lot WHERE user_id = :u AND NOT frozen AND expires_at > :now AND remaining_micro_eur > 0
                ORDER BY expires_at, created_at FOR UPDATE""").param("u", user).param("now", ts(now)).query(this::lot).list();
    }

    public List<Lot> lots(UUID user) {
        return jdbc.sql("SELECT * FROM llm_credit_lot WHERE user_id = :u ORDER BY created_at DESC LIMIT 200")
                .param("u", user).query(this::lot).list();
    }

    /** The ledger, newest first, from `beforeId` (cursor). */
    public List<Map<String, Object>> movements(UUID user, Long beforeId, int limit) {
        return jdbc.sql("""
                SELECT id, lot_id, kind, amount_micro_eur, order_id, reason, created_at FROM llm_credit_movement
                WHERE user_id = :u AND (CAST(:b AS bigint) IS NULL OR id < :b) ORDER BY id DESC LIMIT :l""")
                .param("u", user).param("b", beforeId).param("l", limit).query().listOfRows();
    }

    private void take(UUID lotId, long amount) {
        jdbc.sql("UPDATE llm_credit_lot SET remaining_micro_eur = remaining_micro_eur - :t WHERE id = :id")
                .param("t", amount).param("id", lotId).update();
    }

    private void movement(UUID user, UUID lot, String kind, long amount, UUID usageId, UUID orderId, UUID actor,
            String reason) {
        jdbc.sql("""
                INSERT INTO llm_credit_movement (user_id, lot_id, kind, amount_micro_eur, usage_id, order_id, actor_id, reason)
                VALUES (:u, :lot, :k, :a, :usage, :o, :actor, :r)""")
                .param("u", user).param("lot", lot).param("k", kind).param("a", amount).param("usage", usageId)
                .param("o", orderId).param("actor", actor).param("r", reason).update();
        jdbc.sql("UPDATE llm_wallet SET available_micro_eur = available_micro_eur + :a, updated_at = now() WHERE user_id = :u")
                .param("a", amount).param("u", user).update();
    }

    private Lot lot(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Lot(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class), rs.getString("source"),
                rs.getObject("order_id", UUID.class), rs.getLong("credits_micro_eur"), rs.getLong("remaining_micro_eur"),
                rs.getBoolean("frozen"), instant(rs, "expires_at"), instant(rs, "created_at"), rs.getString("reason"));
    }
}
