package fr.alex_app.api.billing.subscription;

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

/** billing_subscription (CONCEPTION-facturation.md §F6): at most one alive per account and family. */
@Repository
public class SubscriptionRepository {

    public enum Status {
        INCOMPLETE, TRIALING, ACTIVE, PAST_DUE, CANCELED;

        public boolean live() {
            return this == TRIALING || this == ACTIVE || this == PAST_DUE;
        }
    }

    public record Subscription(UUID id, UUID userId, UUID productId, UUID priceId, String family, String provider,
            String externalCheckoutId, String externalId, Status status, Instant trialEnd, Instant trialRemindedAt,
            Instant currentPeriodStart, Instant currentPeriodEnd, boolean cancelAtPeriodEnd, UUID pendingPriceId,
            Instant pendingChangeAt, boolean paymentProcessing, Instant graceUntil, Map<String, Object> buyerSnapshot,
            Instant createdAt) {

        /** Subscribed on the live channel (else on the test one, by a billing tester). */
        public boolean livemode() {
            return !BillingProperties.testCode(provider);
        }

        /** The provider's trial has started: no period paid yet, the trial is the period. */
        public Subscription trialStarted(String externalId, Instant trialEnd, Instant now) {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    Status.TRIALING, trialEnd, null, now, trialEnd, false, null, null, false, null, buyerSnapshot,
                    createdAt);
        }

        /** A period paid: its dates, out of any processing payment and grace. */
        public Subscription withPeriod(String externalId, Status status, Instant start, Instant end) {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    status, trialEnd, trialRemindedAt, start, end, cancelAtPeriodEnd, pendingPriceId, pendingChangeAt,
                    false, null, buyerSnapshot, createdAt);
        }

        /** Unpaid: rights kept until `grace`. */
        public Subscription pastDue(Instant grace) {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    Status.PAST_DUE, trialEnd, trialRemindedAt, currentPeriodStart, currentPeriodEnd, cancelAtPeriodEnd,
                    pendingPriceId, pendingChangeAt, false, grace, buyerSnapshot, createdAt);
        }

        /** Ended: nothing pending any more. */
        public Subscription canceled() {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    Status.CANCELED, trialEnd, trialRemindedAt, currentPeriodStart, currentPeriodEnd, cancelAtPeriodEnd,
                    null, null, false, null, buyerSnapshot, createdAt);
        }

        /** Another offer of the family, the period unchanged; a scheduled change is spent. */
        public Subscription changedTo(UUID newProductId, UUID newPriceId) {
            return new Subscription(id, userId, newProductId, newPriceId, family, provider, externalCheckoutId,
                    externalId, status, trialEnd, trialRemindedAt, currentPeriodStart, currentPeriodEnd,
                    cancelAtPeriodEnd, null, null, paymentProcessing, graceUntil, buyerSnapshot, createdAt);
        }

        /** A change of offer at `at` (null, null: none). */
        public Subscription withPending(UUID pendingPrice, Instant at) {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    status, trialEnd, trialRemindedAt, currentPeriodStart, currentPeriodEnd, cancelAtPeriodEnd,
                    pendingPrice, at, paymentProcessing, graceUntil, buyerSnapshot, createdAt);
        }

        public Subscription withCancelAtPeriodEnd(boolean atPeriodEnd) {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    status, trialEnd, trialRemindedAt, currentPeriodStart, currentPeriodEnd, atPeriodEnd,
                    pendingPriceId, pendingChangeAt, paymentProcessing, graceUntil, buyerSnapshot, createdAt);
        }

        public Subscription withProcessing(boolean processing) {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    status, trialEnd, trialRemindedAt, currentPeriodStart, currentPeriodEnd, cancelAtPeriodEnd,
                    pendingPriceId, pendingChangeAt, processing, graceUntil, buyerSnapshot, createdAt);
        }

        /** The trial ends later: its period too, and its reminder is due again. */
        public Subscription withTrialEnd(Instant end) {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    status, end, null, currentPeriodStart, end, cancelAtPeriodEnd, pendingPriceId, pendingChangeAt,
                    paymentProcessing, graceUntil, buyerSnapshot, createdAt);
        }

        public Subscription withTrialReminded(Instant at) {
            return new Subscription(id, userId, productId, priceId, family, provider, externalCheckoutId, externalId,
                    status, trialEnd, at, currentPeriodStart, currentPeriodEnd, cancelAtPeriodEnd, pendingPriceId,
                    pendingChangeAt, paymentProcessing, graceUntil, buyerSnapshot, createdAt);
        }
    }

    public record Trial(UUID id, String siren, String family, UUID userId, UUID subscriptionId, Instant startedAt,
            UUID resetBy, String resetReason, Instant resetAt) {
    }

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public SubscriptionRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** A checkout opened: an INCOMPLETE row replacing any earlier unfinished one of the family. */
    public UUID insert(UUID userId, UUID productId, UUID priceId, String family, String provider,
            Map<String, Object> buyer, Instant now) {
        jdbc.sql("""
                UPDATE billing_subscription SET status = 'CANCELED', updated_at = :now
                WHERE user_id = :u AND family = :f AND status = 'INCOMPLETE'""")
                .param("u", userId).param("f", family).param("now", ts(now)).update();
        return jdbc.sql("""
                INSERT INTO billing_subscription (user_id, product_id, price_id, family, provider, status, buyer_snapshot,
                    created_at, updated_at)
                VALUES (:u, :product, :price, :f, :provider, 'INCOMPLETE', CAST(:b AS jsonb), :now, :now) RETURNING id""")
                .param("u", userId).param("product", productId).param("price", priceId).param("f", family)
                .param("provider", provider).param("b", json.writeValueAsString(buyer)).param("now", ts(now))
                .query(UUID.class).single();
    }

    public void checkoutOpened(UUID id, String checkoutId) {
        jdbc.sql("UPDATE billing_subscription SET external_checkout_id = :c WHERE id = :id")
                .param("id", id).param("c", checkoutId).update();
    }

    public Optional<Subscription> find(UUID id) {
        return jdbc.sql("SELECT * FROM billing_subscription WHERE id = :id").param("id", id).query(this::map).optional();
    }

    public Optional<Subscription> lock(UUID id) {
        return jdbc.sql("SELECT * FROM billing_subscription WHERE id = :id FOR UPDATE").param("id", id)
                .query(this::map).optional();
    }

    public Optional<Subscription> lockByExternal(String externalId) {
        return jdbc.sql("SELECT * FROM billing_subscription WHERE external_id = :e FOR UPDATE").param("e", externalId)
                .query(this::map).optional();
    }

    public Optional<Subscription> lockByCheckout(String checkoutId) {
        return jdbc.sql("SELECT * FROM billing_subscription WHERE external_checkout_id = :c FOR UPDATE")
                .param("c", checkoutId).query(this::map).optional();
    }

    public Optional<Subscription> live(UUID userId, String family) {
        return jdbc.sql("""
                SELECT * FROM billing_subscription WHERE user_id = :u AND family = :f
                  AND status IN ('TRIALING', 'ACTIVE', 'PAST_DUE')""")
                .param("u", userId).param("f", family).query(this::map).optional();
    }

    public List<Subscription> liveOfUser(UUID userId) {
        return jdbc.sql("""
                SELECT * FROM billing_subscription WHERE user_id = :u AND status IN ('TRIALING', 'ACTIVE', 'PAST_DUE')""")
                .param("u", userId).query(this::map).list();
    }

    public List<Subscription> forUser(UUID userId) {
        return jdbc.sql("""
                SELECT * FROM billing_subscription WHERE user_id = :u AND status <> 'INCOMPLETE'
                ORDER BY created_at DESC""").param("u", userId).query(this::map).list();
    }

    public List<Subscription> liveOfProduct(UUID productId) {
        return jdbc.sql("""
                SELECT * FROM billing_subscription WHERE product_id = :p AND status IN ('TRIALING', 'ACTIVE', 'PAST_DUE')""")
                .param("p", productId).query(this::map).list();
    }

    public List<Subscription> search(String status, UUID productId, UUID userId) {
        return jdbc.sql("""
                SELECT * FROM billing_subscription WHERE status <> 'INCOMPLETE'
                  AND (CAST(:s AS text) IS NULL OR status = :s) AND (CAST(:p AS uuid) IS NULL OR product_id = :p)
                  AND (CAST(:u AS uuid) IS NULL OR user_id = :u)
                ORDER BY COALESCE(trial_end, current_period_end, created_at) LIMIT 1000""")
                .param("s", status).param("p", productId).param("u", userId).query(this::map).list();
    }

    /** Every column a state transition may set, at once. */
    public void save(Subscription s, Instant now) {
        jdbc.sql("""
                UPDATE billing_subscription SET product_id = :product, price_id = :price, external_id = :ext,
                    status = :status, trial_end = :trialEnd, trial_reminded_at = :reminded, current_period_start = :ps,
                    current_period_end = :pe, cancel_at_period_end = :cancel, pending_price_id = :pending,
                    pending_change_at = :pendingAt, payment_processing = :processing, grace_until = :grace,
                    updated_at = :now
                WHERE id = :id""")
                .param("id", s.id()).param("product", s.productId()).param("price", s.priceId())
                .param("ext", s.externalId()).param("status", s.status().name()).param("trialEnd", ts(s.trialEnd()))
                .param("reminded", ts(s.trialRemindedAt())).param("ps", ts(s.currentPeriodStart()))
                .param("pe", ts(s.currentPeriodEnd())).param("cancel", s.cancelAtPeriodEnd())
                .param("pending", s.pendingPriceId()).param("pendingAt", ts(s.pendingChangeAt()))
                .param("processing", s.paymentProcessing()).param("grace", ts(s.graceUntil())).param("now", ts(now))
                .update();
    }

    /** Trials whose end is within `before` and not reminded yet. */
    public List<Subscription> trialsEndingBefore(Instant before) {
        return jdbc.sql("""
                SELECT * FROM billing_subscription WHERE status = 'TRIALING' AND trial_reminded_at IS NULL
                  AND trial_end <= :b""").param("b", ts(before)).query(this::map).list();
    }

    /** The subscriptions of the test channel that still run (purge of the test data). */
    public List<Subscription> liveTest() {
        return jdbc.sql("SELECT * FROM billing_subscription WHERE NOT livemode AND status IN ('TRIALING', 'ACTIVE', 'PAST_DUE')")
                .query(this::map).list();
    }

    public List<Subscription> graceOver(Instant now) {
        return jdbc.sql("SELECT * FROM billing_subscription WHERE status = 'PAST_DUE' AND grace_until <= :now")
                .param("now", ts(now)).query(this::map).list();
    }

    // --- trials, one per SIREN and family

    /** On a channel: a trial of the test channel does not use up the firm's real one. */
    public boolean trialUsed(String siren, String family, boolean live) {
        return jdbc.sql("""
                SELECT count(*) FROM trial_usage WHERE siren = :s AND family = :f AND livemode = :live
                  AND reset_at IS NULL""")
                .param("s", siren).param("f", family).param("live", live).query(Integer.class).single() > 0;
    }

    public void recordTrial(String siren, String family, UUID userId, UUID subscriptionId, Instant now, boolean live) {
        jdbc.sql("""
                INSERT INTO trial_usage (siren, family, user_id, subscription_id, started_at, livemode)
                VALUES (:s, :f, :u, :sub, :now, :live) ON CONFLICT DO NOTHING""")
                .param("s", siren).param("f", family).param("u", userId).param("sub", subscriptionId)
                .param("now", ts(now)).param("live", live).update();
    }

    public List<Trial> trials(String siren) {
        return jdbc.sql("""
                SELECT * FROM trial_usage WHERE CAST(:s AS text) IS NULL OR siren = :s ORDER BY started_at DESC LIMIT 1000""")
                .param("s", siren).query((rs, n) -> new Trial(rs.getObject("id", UUID.class), rs.getString("siren"),
                        rs.getString("family"), rs.getObject("user_id", UUID.class),
                        rs.getObject("subscription_id", UUID.class), instant(rs, "started_at"),
                        rs.getObject("reset_by", UUID.class), rs.getString("reset_reason"), instant(rs, "reset_at")))
                .list();
    }

    public boolean resetTrial(UUID id, UUID admin, String reason, Instant now) {
        return jdbc.sql("""
                UPDATE trial_usage SET reset_by = :a, reset_reason = :r, reset_at = :now WHERE id = :id AND reset_at IS NULL""")
                .param("id", id).param("a", admin).param("r", reason).param("now", ts(now)).update() > 0;
    }

    private Subscription map(ResultSet rs, int n) throws SQLException {
        return new Subscription(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                rs.getObject("product_id", UUID.class), rs.getObject("price_id", UUID.class), rs.getString("family"),
                rs.getString("provider"), rs.getString("external_checkout_id"), rs.getString("external_id"),
                Status.valueOf(rs.getString("status")), instant(rs, "trial_end"), instant(rs, "trial_reminded_at"),
                instant(rs, "current_period_start"), instant(rs, "current_period_end"),
                rs.getBoolean("cancel_at_period_end"), rs.getObject("pending_price_id", UUID.class),
                instant(rs, "pending_change_at"), rs.getBoolean("payment_processing"), instant(rs, "grace_until"),
                json.readValue(rs.getString("buyer_snapshot"), MAP), instant(rs, "created_at"));
    }
}
