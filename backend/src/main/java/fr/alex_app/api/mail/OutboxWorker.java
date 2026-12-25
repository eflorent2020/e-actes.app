package fr.alex_app.api.mail;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.nimbusds.jose.util.JSONObjectUtils;

import fr.alex_app.api.config.EactesProperties;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * Sends due outbox rows every few seconds. Rows are claimed with FOR UPDATE SKIP LOCKED (safe even with two
 * instances), retried with backoff, and their params (live links) are erased once sent. Never logs a link, except
 * in the explicit `log` mode for local development.
 */
@Component
public class OutboxWorker {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);
    private static final List<Duration> BACKOFF = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(30), Duration.ofHours(2));

    private record Row(long id, String recipient, Template template, String locale, Map<String, String> params,
            int attempts) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final MailTransport transport;
    private final String mode;

    public OutboxWorker(JdbcClient jdbc, TransactionTemplate tx, Clock clock, EactesProperties properties) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        EactesProperties.Mail mail = properties.mail();
        this.mode = mail.mode();
        this.transport = switch (mode) {
            case "resend" -> {
                if (mail.resendApiKey() == null || mail.resendApiKey().isBlank()) {
                    throw new IllegalStateException("eactes.mail.mode=resend needs RESEND_API_KEY");
                }
                yield new ResendTransport(mail);
            }
            case "log" -> (key, m) -> {
                log.warn("mail (log mode, local development only) to={} subject={}\n{}", m.to(), m.subject(), m.text());
                return "log-" + key;
            };
            case "disabled" -> null;
            default -> throw new IllegalStateException("eactes.mail.mode must be resend, log or disabled: " + mode);
        };
        log.info("mail: mode {}", mode);
    }

    @Scheduled(fixedDelay = 5, initialDelay = 5, timeUnit = java.util.concurrent.TimeUnit.SECONDS)
    public void sendDue() {
        if (transport != null) {
            tx.executeWithoutResult(status -> claim(10).forEach(this::deliver));
        }
    }

    private List<Row> claim(int limit) {
        return jdbc.sql("""
                SELECT id, recipient, template, locale, params::text AS params, attempts FROM email_outbox
                WHERE status = 'PENDING' AND next_attempt_at <= :now
                ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED""")
                .param("now", ts(clock.instant())).param("limit", limit)
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getString("recipient"),
                        Template.valueOf(rs.getString("template")), rs.getString("locale"),
                        params(rs.getString("params")), rs.getInt("attempts")))
                .list();
    }

    private void deliver(Row row) {
        MailTemplates.Rendered mail = MailTemplates.render(row.template(), row.locale(), row.params());
        Instant now = clock.instant();
        try {
            String providerId = transport.send("eactes-outbox-" + row.id(),
                    new MailTransport.Mail(row.recipient(), mail.subject(), mail.text(), mail.html()));
            jdbc.sql("""
                    UPDATE email_outbox SET status = 'SENT', sent_at = :now, attempts = attempts + 1,
                        params = '{}'::jsonb, resend_id = :providerId, last_error = NULL
                    WHERE id = :id""")
                    .param("id", row.id()).param("now", ts(now)).param("providerId", providerId).update();
            log.info("mail: sent outbox #{} ({})", row.id(), row.template());
        } catch (Exception e) {
            int attempts = row.attempts() + 1;
            boolean giveUp = attempts > BACKOFF.size();
            jdbc.sql("""
                    UPDATE email_outbox SET attempts = :attempts, last_error = :error, next_attempt_at = :next,
                        status = CASE WHEN :giveUp THEN 'FAILED' ELSE 'PENDING' END,
                        params = CASE WHEN :giveUp THEN '{}'::jsonb ELSE params END
                    WHERE id = :id""")
                    .param("id", row.id()).param("attempts", attempts).param("giveUp", giveUp)
                    .param("error", truncate(e.getClass().getSimpleName() + ": " + e.getMessage()))
                    .param("next", ts(now.plus(giveUp ? Duration.ZERO : BACKOFF.get(attempts - 1)))).update();
            log.warn("mail: outbox #{} attempt {} failed{}: {}", row.id(), attempts, giveUp ? " (giving up)" : "",
                    e.getMessage());
        }
    }

    public int deleteOld(Instant sentBefore, Instant failedBefore) {
        return jdbc.sql("""
                DELETE FROM email_outbox
                WHERE (status = 'SENT' AND sent_at < :sent) OR (status = 'FAILED' AND created_at < :failed)""")
                .param("sent", ts(sentBefore)).param("failed", ts(failedBefore)).update();
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Map<String, String> params(String json) {
        try {
            return (Map) JSONObjectUtils.parse(json);
        } catch (java.text.ParseException e) {
            throw new IllegalStateException("unreadable outbox params", e);
        }
    }

    private static String truncate(String value) {
        return value == null || value.length() <= 500 ? value : value.substring(0, 500);
    }
}
