package fr.alex_app.api.billing.payments;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import fr.alex_app.api.billing.BillingSettings;
import fr.alex_app.api.billing.checkout.CheckoutService;
import fr.alex_app.api.billing.subscription.SubscriptionEvents;
import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * The provider's events (CONCEPTION-facturation.md §F8): signature checked before anything is written; recorded
 * once per (provider, event id); processed in the transaction that records it (a failure rolls everything back,
 * the event is kept FAILED, the admins are told, and the provider's retry processes it again); an event whose
 * `livemode` is not its channel's (live / test webhook) is ignored. Order is not guaranteed: the state machines ignore a step back.
 */
@Component
public class PaymentEventProcessor {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventProcessor.class);

    /** The signature did not verify: 400, nothing written. */
    public static class BadSignature extends RuntimeException {
        BadSignature() {
            super("bad signature");
        }
    }

    /** Processing failed: 500, the provider sends it again. */
    public static class ProcessingFailed extends RuntimeException {
        ProcessingFailed(String message) {
            super(message);
        }
    }

    private final JdbcClient jdbc;
    private final Payments payments;
    private final CheckoutService orders;
    private final SubscriptionEvents subscriptions;
    private final AdminEvents events;
    private final AppSettings settings;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PaymentEventProcessor(JdbcClient jdbc, Payments payments, CheckoutService orders,
            SubscriptionEvents subscriptions, AdminEvents events, AppSettings settings,
            PlatformTransactionManager transactions, Clock clock) {
        this.jdbc = jdbc;
        this.payments = payments;
        this.orders = orders;
        this.subscriptions = subscriptions;
        this.events = events;
        this.settings = settings;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    /** Returns the event's final status (PROCESSED, IGNORED); throws BadSignature or ProcessingFailed. */
    public String receive(String providerCode, String rawBody, Map<String, String> headers) {
        PaymentProvider provider = payments.byCode(providerCode).orElseThrow(BadSignature::new);
        PaymentEvent event;
        try {
            event = provider.verify(rawBody, headers);
        } catch (SecurityException | IllegalArgumentException | tools.jackson.core.JacksonException e) {
            throw new BadSignature();
        }
        return process(provider, event, rawBody, false);
    }

    /** Admin replay: the event read again at the provider, processed even if it FAILED before. */
    public String replay(String providerCode, String eventId) {
        PaymentProvider provider = payments.byCode(providerCode).orElseThrow(() -> new ProcessingFailed("provider off"));
        String raw = provider.fetchEvent(eventId);
        if (raw == null) {
            raw = jdbc.sql("SELECT payload::text FROM payment_event WHERE provider = :p AND event_id = :e")
                    .param("p", provider.code()).param("e", eventId).query(String.class).optional()
                    .orElseThrow(() -> new ProcessingFailed("unknown event"));
        }
        PaymentEvent event = provider.translate(raw);
        return process(provider, event, raw, true);
    }

    private String process(PaymentProvider channel, PaymentEvent event, String rawBody, boolean replay) {
        String provider = channel.code();
        Instant received = clock.instant();
        try {
            return tx.execute(status -> {
                int inserted = jdbc.sql("""
                        INSERT INTO payment_event (provider, event_id, type, normalized, received_at, status, payload)
                        VALUES (:p, :id, :type, :norm, :now, 'RECEIVED', CAST(:payload AS jsonb))
                        ON CONFLICT (provider, event_id) DO NOTHING""")
                        .param("p", provider).param("id", event.eventId()).param("type", event.type())
                        .param("norm", event.kind().name()).param("now", ts(received)).param("payload", rawBody).update();
                if (inserted == 0) {
                    String previous = jdbc.sql("""
                            SELECT status FROM payment_event WHERE provider = :p AND event_id = :id FOR UPDATE""")
                            .param("p", provider).param("id", event.eventId()).query(String.class).single();
                    if (!"FAILED".equals(previous) && !"RECEIVED".equals(previous)) {
                        return previous;
                    }
                }
                Outcome outcome = handle(channel, event);
                String result = outcome.processed() ? "PROCESSED" : "IGNORED";
                jdbc.sql("""
                        UPDATE payment_event SET status = :s, processed_at = :now, error = :note
                        WHERE provider = :p AND event_id = :id""")
                        .param("s", result).param("now", ts(clock.instant())).param("note", outcome.note())
                        .param("p", provider).param("id", event.eventId()).update();
                return result;
            });
        } catch (RuntimeException e) {
            String why = e instanceof Outcome.UnknownTarget ? "unknown target: " + e.getMessage()
                    : e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + truncate(e.getMessage()));
            log.warn("payment event {} {} failed: {}", provider, event.eventId(), why);
            tx.executeWithoutResult(s -> {
                // the admins are alerted once per event, at its first failure: the provider retries for days
                boolean first = jdbc.sql("""
                        INSERT INTO payment_event (provider, event_id, type, normalized, received_at, status, error, payload)
                        VALUES (:p, :id, :type, :norm, :now, 'FAILED', :err, CAST(:payload AS jsonb))
                        ON CONFLICT (provider, event_id) DO UPDATE SET status = 'FAILED', error = :err
                        RETURNING (xmax = 0)""")
                        .param("p", provider).param("id", event.eventId()).param("type", event.type())
                        .param("norm", event.kind().name()).param("now", ts(received)).param("err", why)
                        .param("payload", rawBody).query(Boolean.class).single();
                if (first) {
                    events.emailAdmins(Template.BILLING_ADMIN_FULFILLMENT_FAILED,
                            Map.of("event", provider + " " + event.eventId(), "type", event.type(), "error", why), clock.instant());
                }
            });
            throw new ProcessingFailed(why);
        }
    }

    private Outcome handle(PaymentProvider channel, PaymentEvent event) {
        if (event.livemode() != channel.live()) {
            return Outcome.ignored("livemode " + event.livemode() + " on the " + (channel.live() ? "live" : "test")
                    + " channel");
        }
        if (event.kind() == PaymentEvent.Kind.IGNORED) {
            return Outcome.ignored("type not used");
        }
        if (subscriptions.handles(event)) {
            return subscriptions.onEvent(event);
        }
        if (orders.handles(event)) {
            return orders.onEvent(event);
        }
        return Outcome.ignored("type not used");
    }

    /** The payload (personal data) of old events is emptied; the row stays (§F12). */
    @Scheduled(cron = "0 41 3 * * *", zone = "Europe/Paris")
    public void purgePayloads() {
        Instant before = clock.instant().minus(settings.duration(BillingSettings.PAYLOAD_RETENTION));
        jdbc.sql("UPDATE payment_event SET payload = '{}'::jsonb WHERE received_at < :b AND payload <> '{}'::jsonb")
                .param("b", ts(before)).update();
    }

    private static String truncate(String s) {
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
