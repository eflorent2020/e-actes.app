package fr.alex_app.api.billing;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;

/** The billing's emails to an account (CONCEPTION-facturation.md §F14), queued in the caller's transaction. */
@Component
public class BillingMail {

    private final JdbcClient jdbc;
    private final Outbox outbox;
    private final AlexProperties properties;
    private final Clock clock;

    public BillingMail(JdbcClient jdbc, Outbox outbox, AlexProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    /** `page` is a path of the site (the button), or null; never a public link to a document. */
    public void send(UUID userId, Template template, String page, Map<String, String> params) {
        if (userId == null) {
            return;
        }
        jdbc.sql("SELECT email, locale FROM app_user WHERE id = :u").param("u", userId)
                .query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)}).optional().ifPresent(w -> {
                    Map<String, String> all = new java.util.HashMap<>(params);
                    if (page != null && !all.containsKey("link")) {
                        all.put("link", properties.publicUrl().resolve(page).toString());
                    }
                    outbox.enqueue(userId, w[0], template, w[1], all, clock.instant());
                });
    }
}
