package fr.alex_app.api.llm.credits;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.billing.reporting.DeferredRevenueSource;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.llm.LlmSettings;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * The AI credits around the wallet (CONCEPTION-model-router.md §20.3, §20.5, §20.6): the account's view, the
 * admin's gestures and adjustments (no invoice: not a sale), the daily expiry with its notice 30 days before, the
 * nightly ledger check (reported, never corrected), and the purchased credits not consumed yet (deferred revenue).
 */
@Service
public class CreditService implements DeferredRevenueSource {

    private static final Logger log = LoggerFactory.getLogger(CreditService.class);
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(PARIS);

    public record GrantRequest(Long amountMicroEur, Integer validityDays, String reason, String source) {
    }

    public record AdjustRequest(Long amountMicroEur, String reason) {
    }

    private final JdbcClient jdbc;
    private final Wallet wallet;
    private final CreditMail mail;
    private final AdminEvents events;
    private final AppSettings settings;
    private final Clock clock;

    public CreditService(JdbcClient jdbc, Wallet wallet, CreditMail mail, AdminEvents events, AppSettings settings,
            Clock clock) {
        this.jdbc = jdbc;
        this.wallet = wallet;
        this.mail = mail;
        this.events = events;
        this.settings = settings;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ views

    /** `GET /account/llm/wallet`: balance, lots, the ledger page by page (no internal identifiers of others). */
    @Transactional(readOnly = true)
    public Map<String, Object> view(UUID user, Long cursor) {
        Instant now = clock.instant();
        Map<String, Object> out = new LinkedHashMap<>();
        Wallet.State state = jdbc.sql("SELECT available_micro_eur, reserved_micro_eur FROM llm_wallet WHERE user_id = :u")
                .param("u", user).query((rs, n) -> new Wallet.State(rs.getLong(1), rs.getLong(2))).optional()
                .orElse(new Wallet.State(0, 0));
        out.put("available_micro_eur", state.available());
        out.put("reserved_micro_eur", state.reserved());
        out.put("spendable_micro_eur", wallet.spendable(user, state, now));
        out.put("lots", wallet.lots(user).stream().map(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", l.id());
            m.put("source", l.source());
            m.put("credits_micro_eur", l.credits());
            m.put("remaining_micro_eur", l.remaining());
            m.put("frozen", l.frozen());
            m.put("expires_at", l.expiresAt());
            m.put("created_at", l.createdAt());
            return m;
        }).toList());
        List<Map<String, Object>> movements = wallet.movements(user, cursor, 50);
        out.put("movements", movements);
        out.put("next_cursor", movements.size() == 50 ? movements.get(49).get("id") : null);
        return out;
    }

    // ------------------------------------------------------------------ admin

    @Transactional
    public Map<String, Object> grant(UUID admin, UUID user, GrantRequest r) {
        if (r == null || r.amountMicroEur() == null || r.amountMicroEur() <= 0 || r.amountMicroEur() > 10_000_000_000L) {
            throw ApiException.validation("amountMicroEur", "OUT_OF_BOUNDS", "Between 1 and 10 000 € in micro-euros.");
        }
        if (r.reason() == null || r.reason().isBlank()) {
            throw ApiException.validation("reason", "REQUIRED", "Why these credits.");
        }
        Wallet.Source source = "COMPENSATION".equals(r.source()) ? Wallet.Source.COMPENSATION : Wallet.Source.ADMIN_GRANT;
        Duration validity = r.validityDays() == null ? settings.duration(LlmSettings.CREDITS_VALIDITY)
                : Duration.ofDays(r.validityDays());
        if (validity.toDays() < 1 || validity.toDays() > 1095) {
            throw ApiException.validation("validityDays", "OUT_OF_BOUNDS", "Between 1 and 1095 days.");
        }
        user(user);
        Instant now = clock.instant();
        Instant expires = now.plus(validity);
        UUID lot = wallet.grant(user, source, r.amountMicroEur(), expires, null, admin, r.reason().strip());
        events.record(admin, "user:" + user, "LLM_CREDITS_GRANTED", Map.of("lot", lot.toString(),
                "amountMicroEur", r.amountMicroEur(), "source", source.name(), "reason", r.reason().strip()), now);
        mail.send(user, Template.LLM_CREDITS_ADDED, Map.of("amount", CreditMail.euros(r.amountMicroEur()),
                "date", DAY.format(expires)));
        return Map.of("lotId", lot, "expiresAt", expires);
    }

    /**
     * A signed correction. Negative: taken from the lots by expiry, the excess as a debt (the wallet goes negative);
     * positive: only to repay a debt (more credits are a gesture: a lot with its expiry).
     */
    @Transactional
    public Map<String, Object> adjust(UUID admin, UUID user, AdjustRequest r) {
        if (r == null || r.amountMicroEur() == null || r.amountMicroEur() == 0) {
            throw ApiException.validation("amountMicroEur", "REQUIRED", "A signed amount in micro-euros.");
        }
        if (r.reason() == null || r.reason().isBlank()) {
            throw ApiException.validation("reason", "REQUIRED", "Why the adjustment.");
        }
        user(user);
        Instant now = clock.instant();
        Wallet.State state = wallet.lock(user);
        long amount = r.amountMicroEur();
        String reason = r.reason().strip();
        if (amount > 0) {
            long lots = jdbc.sql("SELECT COALESCE(sum(remaining_micro_eur), 0) FROM llm_credit_lot WHERE user_id = :u")
                    .param("u", user).query(Long.class).single();
            long debt = lots - state.available();
            if (amount > debt) {
                throw ApiException.validation("amountMicroEur", "NO_DEBT",
                        "A positive adjustment only repays a debt (" + debt + "); give credits instead.");
            }
            wallet.debt(user, amount, "ADJUST", null, admin, reason);
        } else {
            long left = -amount;
            for (Wallet.Lot l : wallet.spendableLots(user, now)) {
                left -= wallet.takeFromLot(l.id(), left, "ADJUST", null, admin, reason);
                if (left == 0) {
                    break;
                }
            }
            if (left > 0) {
                wallet.debt(user, -left, "ADJUST", null, admin, reason);
            }
        }
        events.record(admin, "user:" + user, "LLM_CREDITS_ADJUSTED", Map.of("amountMicroEur", amount, "reason", reason), now);
        return view(user, null);
    }

    // ------------------------------------------------------------------ jobs

    /** Notices 30 days before, then the remainder of expired lots (EXPIRE). */
    @Scheduled(cron = "0 10 4 * * *", zone = "Europe/Paris")
    @Transactional
    public void expire() {
        Instant now = clock.instant();
        jdbc.sql("""
                SELECT id, user_id, remaining_micro_eur, expires_at FROM llm_credit_lot
                WHERE expiry_notified_at IS NULL AND remaining_micro_eur > 0 AND expires_at > :now AND expires_at <= :soon
                FOR UPDATE SKIP LOCKED""")
                .param("now", ts(now)).param("soon", ts(now.plus(Duration.ofDays(30))))
                .query((rs, n) -> new Object[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3),
                        fr.alex_app.api.common.Sql.instant(rs, "expires_at")}).list()
                .forEach(l -> {
                    mail.send((UUID) l[1], Template.LLM_CREDITS_EXPIRING, Map.of("amount", CreditMail.euros((Long) l[2]),
                            "date", DAY.format((Instant) l[3])));
                    jdbc.sql("UPDATE llm_credit_lot SET expiry_notified_at = :now WHERE id = :id")
                            .param("id", l[0]).param("now", ts(now)).update();
                });
        List<UUID> due = jdbc.sql("""
                SELECT id FROM llm_credit_lot WHERE remaining_micro_eur > 0 AND expires_at <= :now ORDER BY user_id""")
                .param("now", ts(now)).query(UUID.class).list();
        for (UUID lot : due) {
            wallet.takeFromLot(lot, Long.MAX_VALUE, "EXPIRE", null, null, null);
        }
    }

    /** Σ movements = balance, Σ movements of a lot = its remainder, remainders ≥ 0: mismatches emailed, never fixed. */
    @Scheduled(cron = "0 50 3 * * *", zone = "Europe/Paris")
    public void nightlyCheck() {
        List<Map<String, Object>> mismatches = check();
        if (!mismatches.isEmpty()) {
            log.error("AI credits ledger: {} mismatch(es)", mismatches.size());
            events.emailAdmins(Template.LLM_ADMIN_LEDGER_MISMATCH, Map.of("count", Integer.toString(mismatches.size())),
                    clock.instant());
        }
    }

    public List<Map<String, Object>> check() {
        List<Map<String, Object>> out = new java.util.ArrayList<>(jdbc.sql("""
                SELECT w.user_id, 'WALLET' AS scope, w.available_micro_eur AS recorded,
                       COALESCE((SELECT sum(amount_micro_eur) FROM llm_credit_movement m WHERE m.user_id = w.user_id), 0)
                           AS ledger
                FROM llm_wallet w""").query().listOfRows().stream()
                .filter(r -> ((Number) r.get("recorded")).longValue() != ((Number) r.get("ledger")).longValue()).toList());
        out.addAll(jdbc.sql("""
                SELECT l.user_id, 'LOT ' || l.id AS scope, l.remaining_micro_eur AS recorded,
                       COALESCE((SELECT sum(amount_micro_eur) FROM llm_credit_movement m WHERE m.lot_id = l.id), 0) AS ledger
                FROM llm_credit_lot l""").query().listOfRows().stream()
                .filter(r -> ((Number) r.get("recorded")).longValue() != ((Number) r.get("ledger")).longValue()).toList());
        return out;
    }

    // ------------------------------------------------------------------ deferred revenue

    @Override
    public String label() {
        return "llm-credits";
    }

    /** Purchased credits not consumed yet, valued at their order's price excluding VAT. */
    @Override
    public long amountHtCents(Instant at) {
        return jdbc.sql("""
                SELECT COALESCE(sum(o.amount_ht_cents * l.remaining_micro_eur / l.credits_micro_eur), 0)::bigint
                FROM llm_credit_lot l JOIN billing_order o ON o.id = l.order_id
                WHERE l.source = 'PURCHASE' AND o.livemode AND l.expires_at > :at""").param("at", ts(at)).query(Long.class).single();
    }

    /** `GET /admin/llm/credits/liability?month`: the month's movements by kind and source, and what remains. */
    @Transactional(readOnly = true)
    public Map<String, Object> liability(String month) {
        YearMonth m = month == null ? YearMonth.now(clock.withZone(PARIS)) : YearMonth.parse(month);
        Instant from = m.atDay(1).atStartOfDay(PARIS).toInstant();
        Instant to = LocalDate.from(m.plusMonths(1).atDay(1)).atStartOfDay(PARIS).toInstant();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("month", m.toString());
        out.put("movements", jdbc.sql("""
                SELECT COALESCE(l.source, 'NONE') AS source, mv.kind, sum(mv.amount_micro_eur) AS amount_micro_eur,
                       count(*) AS movements
                FROM llm_credit_movement mv LEFT JOIN llm_credit_lot l ON l.id = mv.lot_id
                WHERE mv.created_at >= :from AND mv.created_at < :to GROUP BY 1, 2 ORDER BY 1, 2""")
                .param("from", ts(from)).param("to", ts(to)).query().listOfRows());
        out.put("remainingAtEndMicroEur", jdbc.sql("""
                SELECT COALESCE(l.source, 'NONE') AS source, sum(mv.amount_micro_eur) AS amount_micro_eur
                FROM llm_credit_movement mv LEFT JOIN llm_credit_lot l ON l.id = mv.lot_id
                WHERE mv.created_at < :to GROUP BY 1 ORDER BY 1""").param("to", ts(to)).query().listOfRows());
        out.put("deferredRevenueHtCentsNow", amountHtCents(clock.instant()));
        return out;
    }

    private void user(UUID user) {
        if (jdbc.sql("SELECT count(*) FROM app_user WHERE id = :u").param("u", user).query(Integer.class).single() == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such user.");
        }
    }
}
