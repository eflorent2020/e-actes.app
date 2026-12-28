package fr.alex_app.api.llm.access;

import static fr.alex_app.api.common.Sql.ts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.UserRepository;
import fr.alex_app.api.billing.entitlement.Entitlement;
import fr.alex_app.api.billing.entitlement.EntitlementRepository;
import fr.alex_app.api.billing.entitlement.EntitlementService;
import fr.alex_app.api.billing.entitlement.RoleSync;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * The AI given away by an admin, in one action (CONCEPTION-model-router.md §9.6): a right on the product
 * `ia-offert` (role LLM_ROUTER, plan `offert`), a monthly budget for that account, an end date. Not a sale: no order,
 * no invoice. Also tells an account when its access to the router ended.
 */
@Service
public class LlmOfferService {

    static final String PRODUCT = "ia-offert";
    private static final Duration MAX_LENGTH = Duration.ofDays(366);

    public record OfferRequest(Long monthlyBudgetMicroEur, Instant validUntil, Long giftCreditsMicroEur,
            String reason) {
    }

    public record Offer(UUID userId, String email, UUID entitlementId, Instant validFrom, Instant validUntil,
            Long monthlyBudgetMicroEur, String reason, UUID grantedBy) {
    }

    private final EntitlementService entitlements;
    private final EntitlementRepository rights;
    private final UserRepository users;
    private final JdbcClient jdbc;
    private final Outbox outbox;
    private final AdminEvents events;
    private final AlexProperties properties;
    private final Clock clock;

    public LlmOfferService(EntitlementService entitlements, EntitlementRepository rights, UserRepository users,
            JdbcClient jdbc, Outbox outbox, AdminEvents events, AlexProperties properties, Clock clock) {
        this.entitlements = entitlements;
        this.rights = rights;
        this.users = users;
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Offer> offers() {
        return rights.liveOfProduct(PRODUCT, clock.instant()).stream().map(this::offer).toList();
    }

    @Transactional
    public Offer grant(UUID admin, UUID userId, OfferRequest r) {
        Instant now = clock.instant();
        if (live(userId).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_OFFERED", "Change the current offer (PATCH) instead.");
        }
        validate(r, now);
        UserRepository.User user = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such user."));
        List<Entitlement> rows = entitlements.grantByAdmin(admin, userId, PRODUCT, r.validUntil(), r.reason());
        setBudget(userId, r.monthlyBudgetMicroEur(), now);
        events.record(admin, "user:" + userId, "LLM_OFFER_GRANTED",
                Map.of("monthlyBudgetMicroEur", r.monthlyBudgetMicroEur(), "validUntil", r.validUntil().toString()), now);
        outbox.enqueue(userId, user.email(), Template.LLM_OFFER_GRANTED, user.locale(),
                Map.of("until", r.validUntil().atZone(ZoneId.of("Europe/Paris")).toLocalDate().toString(),
                        "budget", euros(r.monthlyBudgetMicroEur()),
                        "link", properties.publicUrl().resolve("/compte/assistant-ia").toString()), now);
        return offer(rows.get(0));
    }

    @Transactional
    public Offer change(UUID admin, UUID userId, OfferRequest r) {
        Instant now = clock.instant();
        Entitlement e = live(userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                "No AI offer for this account."));
        if (r.validUntil() != null) {
            if (!r.validUntil().isAfter(now) || r.validUntil().isAfter(now.plus(MAX_LENGTH))) {
                throw ApiException.validation("validUntil", "OUT_OF_BOUNDS", "In the future, 12 months at most.");
            }
            entitlements.extend(userId, e.grantGroup(), r.validUntil());
        }
        if (r.monthlyBudgetMicroEur() != null) {
            if (r.monthlyBudgetMicroEur() < 0) {
                throw ApiException.validation("monthlyBudgetMicroEur", "OUT_OF_BOUNDS", "≥ 0.");
            }
            setBudget(userId, r.monthlyBudgetMicroEur(), now);
        }
        events.record(admin, "user:" + userId, "LLM_OFFER_CHANGED",
                Map.of("monthlyBudgetMicroEur", String.valueOf(r.monthlyBudgetMicroEur()),
                        "validUntil", String.valueOf(r.validUntil())), now);
        return offer(rights.find(e.id()).orElseThrow());
    }

    @Transactional
    public void end(UUID admin, UUID userId) {
        Entitlement e = live(userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                "No AI offer for this account."));
        entitlements.endByAdmin(admin, userId, e.id());
        setBudget(userId, null, clock.instant());
    }

    /** The access to the router ended (last right gone): the account is told, once. */
    @EventListener
    public void onRoleChanged(RoleSync.RoleChanged e) {
        if (!"LLM_ROUTER".equals(e.role()) || e.added()) {
            return;
        }
        users.findById(e.userId()).ifPresent(u -> outbox.enqueue(u.id(), u.email(), Template.LLM_ACCESS_ENDED,
                u.locale(), Map.of("link", properties.publicUrl().resolve("/compte/assistant-ia").toString()),
                clock.instant()));
    }

    private java.util.Optional<Entitlement> live(UUID userId) {
        Instant now = clock.instant();
        return rights.forUser(userId).stream().filter(x -> PRODUCT.equals(x.productCode()) && x.liveAt(now)).findFirst();
    }

    private void validate(OfferRequest r, Instant now) {
        if (r.validUntil() == null || !r.validUntil().isAfter(now) || r.validUntil().isAfter(now.plus(MAX_LENGTH))) {
            throw ApiException.validation("validUntil", "OUT_OF_BOUNDS", "Required: in the future, 12 months at most.");
        }
        if (r.monthlyBudgetMicroEur() == null || r.monthlyBudgetMicroEur() < 0) {
            throw ApiException.validation("monthlyBudgetMicroEur", "REQUIRED", "The monthly credits, micro-euros, ≥ 0.");
        }
        if (r.giftCreditsMicroEur() != null && r.giftCreditsMicroEur() > 0) {
            throw ApiException.validation("giftCreditsMicroEur", "NOT_AVAILABLE_YET",
                    "Credits offered on top arrive with the credits wallet.");
        }
    }

    private void setBudget(UUID userId, Long budget, Instant now) {
        jdbc.sql("""
                INSERT INTO llm_user_limit (user_id, monthly_budget_micro_eur, updated_at) VALUES (:u, :b, :now)
                ON CONFLICT (user_id) DO UPDATE SET monthly_budget_micro_eur = :b, updated_at = :now""")
                .param("u", userId).param("b", budget).param("now", ts(now)).update();
    }

    private Offer offer(Entitlement e) {
        Long budget = jdbc.sql("SELECT monthly_budget_micro_eur FROM llm_user_limit WHERE user_id = :u")
                .param("u", e.userId()).query((rs, n) -> (Long) rs.getObject(1)).optional().orElse(null);
        String email = users.findById(e.userId()).map(UserRepository.User::email).orElse(null);
        return new Offer(e.userId(), email, e.id(), e.validFrom(), e.validUntil(), budget, e.reason(), e.grantedBy());
    }

    /** micro-euros as a French amount. (pure) */
    static String euros(long micro) {
        return BigDecimal.valueOf(micro).divide(BigDecimal.valueOf(1_000_000), 2, RoundingMode.HALF_UP).toPlainString()
                .replace('.', ',');
    }

}
