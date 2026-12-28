package fr.alex_app.api.llm.metering;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;
import fr.alex_app.api.llm.auth.LlmCaller;
import fr.alex_app.api.llm.config.LlmConfig.ProviderKey;
import fr.alex_app.api.llm.config.LlmConfigRepository;
import fr.alex_app.api.llm.policy.Policy;
import fr.alex_app.api.llm.pricing.Pricing;
import fr.alex_app.api.llm.routing.RoutePlanner.Candidate;

/**
 * Reservation before the call, settlement after (CONCEPTION-model-router.md §8.3): two short transactions, no
 * connection held during the provider call (the pool has 5, shared with mcp). The reservation is the most a
 * request may cost (estimated input, capped output, most expensive candidate); the settlement debits what the
 * served route really cost. Also the per-account rate and concurrent-request limits (memory, one instance).
 */
@Component
public class UsageMeter {

    private static final Logger log = LoggerFactory.getLogger(UsageMeter.class);
    static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    public record Start(UUID requestId, LlmCaller caller, Policy policy, List<Candidate> candidates,
            long estimatedInputTokens, long maxOutputTokens, boolean stream) {
    }

    public enum Status {
        DONE, FAILED, ESTIMATED
    }

    public record End(UUID requestId, Candidate served, ProviderKey key, Usage usage, Status status, int attempts,
            String requestedRoute, String failoverReason, String reasoningEffort, int upstreamStatus,
            long firstByteMillis, long durationMillis, String errorCode) {
    }

    /** A request in flight: what was reserved where (included credits of the period, then the wallet). */
    private record Open(UUID userId, UUID keyId, Instant periodStart, Instant keyPeriodStart, long reserve,
            long allowanceReserve, long walletReserve, Policy policy) {
    }

    private record Reserved(Instant periodStart, Instant keyPeriodStart, long allowance, long wallet) {
    }

    private record Minute(long minute, int count) {
    }

    /** Inside the reservation transaction: not enough credits (rolls it back). */
    private static final class AllowanceUsedUp extends RuntimeException {
        private final Instant periodStart;
        private final long allowance;

        AllowanceUsedUp(Instant periodStart, long allowance) {
            super(null, null, false, false);
            this.periodStart = periodStart;
            this.allowance = allowance;
        }
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final LlmConfigRepository config;
    private final LlmAlerts alerts;
    private final fr.alex_app.api.llm.credits.PeriodService periods;
    private final fr.alex_app.api.llm.credits.Wallet wallet;
    private final Clock clock;
    private final Map<UUID, Open> open = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> inFlight = new ConcurrentHashMap<>();
    private final Map<UUID, Minute> perMinute = new ConcurrentHashMap<>();

    public UsageMeter(JdbcClient jdbc, TransactionTemplate tx, LlmConfigRepository config, LlmAlerts alerts,
            fr.alex_app.api.llm.credits.PeriodService periods, fr.alex_app.api.llm.credits.Wallet wallet, Clock clock) {
        this.periods = periods;
        this.wallet = wallet;
        this.jdbc = jdbc;
        this.tx = tx;
        this.config = config;
        this.alerts = alerts;
        this.clock = clock;
    }

    /** Throws rate_limit_exceeded or insufficient_quota when the request may not start. */
    public void begin(Start s) {
        UUID user = s.caller().userId();
        rate(user, s.policy());
        AtomicInteger running = inFlight.computeIfAbsent(user, x -> new AtomicInteger());
        if (running.incrementAndGet() > s.policy().concurrentStreams()) {
            running.decrementAndGet();
            throw limited("Too many simultaneous requests for this account (" + s.policy().concurrentStreams() + ").", 5);
        }
        try {
            long reserve = reserve(s);
            Reserved r;
            try {
                r = tx.execute(t -> reserveTx(s, reserve));
            } catch (AllowanceUsedUp used) {
                tx.executeWithoutResult(t -> alerts.refused(user, used.periodStart, used.allowance));
                throw quota("Your AI credits (included and bought) are used up.");
            }
            open.put(s.requestId(), new Open(user, s.caller().keyId(), r.periodStart(), r.keyPeriodStart(), reserve,
                    r.allowance(), r.wallet(), s.policy()));
        } catch (RuntimeException e) {
            running.decrementAndGet();
            throw e;
        }
    }

    public void end(End e) {
        Open o = open.remove(e.requestId());
        if (o == null) {
            return; // begin refused it: nothing reserved
        }
        try {
            tx.executeWithoutResult(t -> settleTx(e, o));
        } catch (RuntimeException ex) {
            log.error("metering: settlement of {} failed (the sweeper will settle it)", e.requestId(), ex);
        } finally {
            AtomicInteger running = inFlight.get(o.userId());
            if (running != null) {
                running.decrementAndGet();
            }
        }
    }

    // --- reservation (tx 1)

    /**
     * Locks the period, then the wallet (always in this order); the reservation goes on the included credits first,
     * the rest on the wallet; a negative wallet (a refund forced beyond what remained) blocks consumption.
     */
    private Reserved reserveTx(Start s, long reserve) {
        UUID user = s.caller().userId();
        Instant now = clock.instant();
        fr.alex_app.api.llm.credits.PeriodService.Period period = periods.currentForUpdate(user, s.policy().plan().id(),
                s.policy().monthlyBudgetMicroEur(), now);
        long onAllowance = Math.min(reserve, period.available());
        long onWallet = reserve - onAllowance;
        if (onWallet > 0) {
            fr.alex_app.api.llm.credits.Wallet.State w = wallet.lock(user);
            if (w.available() < 0) {
                throw quota("Your AI credits balance is negative: contact us.");
            }
            if (onWallet > wallet.spendable(user, w, now)) {
                throw new AllowanceUsedUp(period.start(), period.allowance()); // rolled back: the email is sent after
            }
        }
        Period p = Period.calendar(now);
        Long keyBudget = s.caller().keyMonthlyBudgetMicroEur();
        if (keyBudget != null) {
            jdbc.sql("""
                    INSERT INTO llm_key_usage_period (api_key_id, period_start) VALUES (:k, :start)
                    ON CONFLICT DO NOTHING""").param("k", s.caller().keyId()).param("start", ts(p.start())).update();
            long[] k = jdbc.sql("""
                    SELECT spent_micro_eur, reserved_micro_eur FROM llm_key_usage_period
                    WHERE api_key_id = :k AND period_start = :start FOR UPDATE""")
                    .param("k", s.caller().keyId()).param("start", ts(p.start()))
                    .query((rs, n) -> new long[] {rs.getLong(1), rs.getLong(2)}).single();
            if (reserve > keyBudget - k[0] - k[1]) {
                throw quota("This API key's own monthly budget is used up.");
            }
        }
        jdbc.sql("UPDATE llm_usage_period SET reserved_micro_eur = reserved_micro_eur + :r WHERE user_id = :u AND period_start = :start")
                .param("r", onAllowance).param("u", user).param("start", ts(period.start())).update();
        wallet.reserve(user, onWallet);
        jdbc.sql("UPDATE llm_key_usage_period SET reserved_micro_eur = reserved_micro_eur + :r WHERE api_key_id = :k AND period_start = :start")
                .param("r", reserve).param("k", s.caller().keyId()).param("start", ts(p.start())).update();
        jdbc.sql("""
                INSERT INTO llm_usage (id, user_id, api_key_id, period_start, key_period_start, requested_route, status,
                    stream, reserved_micro_eur, allowance_reserved_micro_eur, wallet_reserved_micro_eur, plan_factor_bp,
                    created_at)
                VALUES (:id, :u, :k, :start, :kstart, :route, 'PENDING', :stream, :r, :ra, :rw, :factor, :now)""")
                .param("id", s.requestId()).param("u", user).param("k", s.caller().keyId())
                .param("start", ts(period.start())).param("kstart", ts(p.start()))
                .param("route", s.candidates().isEmpty() ? null : s.candidates().get(0).model().routeId())
                .param("stream", s.stream()).param("r", reserve).param("ra", onAllowance).param("rw", onWallet)
                .param("factor", s.policy().priceFactorBp()).param("now", ts(now)).update();
        return new Reserved(period.start(), p.start(), onAllowance, onWallet);
    }

    /** The most this request may cost: estimated input, capped output, at the most expensive candidate. */
    private long reserve(Start s) {
        long max = 0;
        for (Candidate c : s.candidates()) {
            Long fx = config.fxRate(c.provider().priceCurrency(), clock.instant()).orElse(null);
            if (fx == null) {
                continue;
            }
            long out = Math.min(s.maxOutputTokens(), c.model().maxOutputTokens());
            Pricing.Amount a = Pricing.price(rates(c, fx), new Pricing.Tokens(s.estimatedInputTokens(), 0, out),
                    s.policy().priceFactorBp());
            max = Math.max(max, a.billedMicroEur());
        }
        return max;
    }

    // --- settlement (tx 2)

    private void settleTx(End e, Open o) {
        Instant now = clock.instant();
        long cost = 0;
        long billed = 0;
        Long fx = null;
        Candidate c = e.served();
        Usage u = e.usage() == null ? Usage.NONE : e.usage();
        if (c != null && u.prompt() + u.completion() > 0) {
            fx = config.fxRate(c.provider().priceCurrency(), now).orElse(null);
            if (fx == null) {
                billed = o.reserve(); // no rate: the reservation is the conservative price
            } else {
                Pricing.Amount a = Pricing.price(rates(c, fx), new Pricing.Tokens(u.prompt(), u.cached(), u.completion()),
                        o.policy().priceFactorBp());
                cost = a.costMicroEur();
                billed = a.billedMicroEur();
            }
        }
        settle(e.requestId(), o.userId(), o.keyId(), o.periodStart(), o.keyPeriodStart(), o.allowanceReserve(),
                o.walletReserve(), billed, cost, fx, c, e, u, now);
    }

    /**
     * The real amount: on the included credits first, then on the wallet's lots by expiry; what neither covers
     * (the estimate was short) stays on the period. Reservations released. Locks: period, then wallet.
     */
    private void settle(UUID requestId, UUID user, UUID keyId, Instant periodStart, Instant keyPeriodStart,
            long allowanceReserve, long walletReserve, long billed, long cost, Long fx, Candidate c, End e, Usage u,
            Instant now) {
        long[] before = jdbc.sql("""
                SELECT allowance_micro_eur, allowance_spent_micro_eur FROM llm_usage_period
                WHERE user_id = :u AND period_start = :start FOR UPDATE""")
                .param("u", user).param("start", ts(periodStart))
                .query((rs, n) -> new long[] {rs.getLong(1), rs.getLong(2)}).single();
        long fromAllowance = Math.max(0, Math.min(billed, before[0] - before[1]));
        long rest = billed - fromAllowance;
        long fromWallet = 0;
        Long walletLeft = null;
        if (rest > 0 || walletReserve > 0) {
            wallet.lock(user);
            wallet.release(user, walletReserve);
            fromWallet = wallet.consume(user, rest, requestId, now);
            walletLeft = wallet.spendable(user, wallet.lock(user), now);
        }
        long onPeriod = billed - fromWallet;
        jdbc.sql("""
                UPDATE llm_usage_period SET spent_micro_eur = spent_micro_eur + :billed,
                    allowance_spent_micro_eur = allowance_spent_micro_eur + :allowance, cost_micro_eur = cost_micro_eur + :cost,
                    reserved_micro_eur = GREATEST(reserved_micro_eur - :r, 0), requests = requests + 1,
                    input_tokens = input_tokens + :in, cached_input_tokens = cached_input_tokens + :cached,
                    output_tokens = output_tokens + :out, reasoning_tokens = reasoning_tokens + :reasoning
                WHERE user_id = :u AND period_start = :start""")
                .param("billed", billed).param("allowance", onPeriod).param("cost", cost).param("r", allowanceReserve)
                .param("in", u.prompt()).param("cached", u.cached()).param("out", u.completion())
                .param("reasoning", u.reasoning()).param("u", user).param("start", ts(periodStart)).update();
        if (keyId != null) {
            jdbc.sql("""
                    UPDATE llm_key_usage_period SET spent_micro_eur = spent_micro_eur + :billed,
                        reserved_micro_eur = GREATEST(reserved_micro_eur - :r, 0)
                    WHERE api_key_id = :k AND period_start = :start""")
                    .param("billed", billed).param("r", allowanceReserve + walletReserve).param("k", keyId)
                    .param("start", ts(keyPeriodStart == null ? Period.calendar(now).start() : keyPeriodStart)).update();
        }
        if (e != null) {
            jdbc.sql("""
                    UPDATE llm_usage SET status = :status, model_id = :model, route_id = :route, provider_id = :provider,
                        provider_key_id = :key, region = :region, upstream_model = :upstream, reasoning_effort = :effort,
                        cost_micro_eur = :cost, billed_micro_eur = :billed, margin_bp = :margin, price_currency = :currency,
                        fx_rate_micro = :fx, input_tokens = :in, cached_input_tokens = :cached, output_tokens = :out,
                        reasoning_tokens = :reasoning, attempts = :attempts, failover_reason = :reason,
                        upstream_status = :ustatus, latency_first_byte_ms = :first, duration_ms = :duration,
                        error_code = :error, wallet_spent_micro_eur = :wallet, finished_at = :now WHERE id = :id""")
                    .param("status", e.status().name()).param("model", c == null ? null : c.model().id())
                    .param("route", c == null ? e.requestedRoute() : c.model().routeId())
                    .param("provider", c == null ? null : c.provider().id())
                    .param("key", e.key() == null ? null : e.key().id())
                    .param("region", c == null ? null : c.provider().region().name())
                    .param("upstream", c == null ? null : c.model().upstreamModel()).param("effort", e.reasoningEffort())
                    .param("cost", cost).param("billed", billed).param("margin", c == null ? null : c.model().marginBp())
                    .param("currency", c == null ? null : c.provider().priceCurrency()).param("fx", fx)
                    .param("in", u.prompt()).param("cached", u.cached()).param("out", u.completion())
                    .param("reasoning", u.reasoning()).param("attempts", e.attempts()).param("reason", e.failoverReason())
                    .param("ustatus", e.upstreamStatus()).param("first", (int) Math.min(e.firstByteMillis(), Integer.MAX_VALUE))
                    .param("duration", (int) Math.min(e.durationMillis(), Integer.MAX_VALUE)).param("error", e.errorCode())
                    .param("wallet", fromWallet)
                    .param("now", ts(now)).param("id", requestId).update();
        }
        alerts.afterDebit(user, periodStart, before[0], before[1], before[1] + onPeriod, cost, now);
        if (fromWallet > 0 || walletLeft != null) {
            alerts.afterWallet(user, periodStart, fromWallet, walletLeft == null ? 0 : walletLeft, now);
        }
        if (e == null) {
            jdbc.sql("UPDATE llm_usage SET wallet_spent_micro_eur = :w WHERE id = :id").param("w", fromWallet)
                    .param("id", requestId).update();
        }
    }

    /** Requests reserved more than 15 minutes ago and never settled (a crash): billed at their reservation. */
    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT5M")
    public void sweep() {
        Instant cutoff = clock.instant().minusSeconds(15 * 60);
        List<Object[]> stale = jdbc.sql("""
                SELECT id, user_id, api_key_id, period_start, reserved_micro_eur, key_period_start,
                       allowance_reserved_micro_eur, wallet_reserved_micro_eur FROM llm_usage
                WHERE status = 'PENDING' AND created_at < :cutoff LIMIT 500""")
                .param("cutoff", ts(cutoff))
                .query((rs, n) -> new Object[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), fr.alex_app.api.common.Sql.instant(rs, "period_start"), rs.getLong(5),
                        fr.alex_app.api.common.Sql.instant(rs, "key_period_start"), rs.getLong(7), rs.getLong(8)})
                .list();
        for (Object[] r : stale) {
            UUID id = (UUID) r[0];
            if (open.containsKey(id)) {
                continue; // still running (a 10-minute stream is not stale)
            }
            tx.executeWithoutResult(t -> {
                long reserve = (Long) r[4];
                long onWallet = (Long) r[7];
                // a row without the split (lot 4) reserved everything on the period
                long onAllowance = (Long) r[6] + onWallet == 0 ? reserve : (Long) r[6];
                settle(id, (UUID) r[1], (UUID) r[2], (Instant) r[3], (Instant) r[5], onAllowance, onWallet, reserve, 0,
                        null, null, null, Usage.NONE, clock.instant());
                jdbc.sql("UPDATE llm_usage SET status = 'ESTIMATED', billed_micro_eur = :b, error_code = 'swept', finished_at = :now WHERE id = :id")
                        .param("b", reserve).param("now", ts(clock.instant())).param("id", id).update();
            });
        }
    }

    // --- limits

    private void rate(UUID user, Policy p) {
        long minute = clock.millis() / 60_000;
        Minute m = perMinute.compute(user, (k, v) -> v == null || v.minute() != minute ? new Minute(minute, 1)
                : new Minute(minute, v.count() + 1));
        if (m.count() > p.requestsPerMinute()) {
            throw limited("Too many requests for this account (" + p.requestsPerMinute() + " per minute).",
                    60 - (clock.millis() / 1000) % 60);
        }
    }

    private static Pricing.Rates rates(Candidate c, long fx) {
        return new Pricing.Rates(c.model().costInput(), c.model().costCachedInput(), c.model().costOutput(), fx,
                c.model().marginBp(), c.model().minChargeMicroEur());
    }

    private static OpenAiException limited(String message, long retryAfter) {
        return new OpenAiException(HttpStatus.TOO_MANY_REQUESTS, "rate_limit_exceeded", "requests", message, true,
                retryAfter);
    }

    private static OpenAiException quota(String message) {
        return new OpenAiException(HttpStatus.TOO_MANY_REQUESTS, "insufficient_quota", "insufficient_quota",
                message + " Top up from https://www.alex-app.fr/compte/assistant-ia", false, null);
    }

    /** A period: calendar month in Paris time. */
    public record Period(Instant start, Instant end) {

        /** (pure, tested) */
        public static Period calendar(Instant now) {
            LocalDate first = now.atZone(PARIS).toLocalDate().withDayOfMonth(1);
            return new Period(first.atStartOfDay(PARIS).toInstant(), first.plusMonths(1).atStartOfDay(PARIS).toInstant());
        }
    }
}
