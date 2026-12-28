package fr.alex_app.api.llm.credits;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;

/** The AI credits' own emails (§20.7), with the link to the account's AI page. */
@Component
class CreditMail {

    private final JdbcClient jdbc;
    private final Outbox outbox;
    private final AlexProperties properties;
    private final Clock clock;

    CreditMail(JdbcClient jdbc, Outbox outbox, AlexProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    void send(UUID user, Template template, Map<String, String> params) {
        jdbc.sql("SELECT email, locale FROM app_user WHERE id = :u").param("u", user)
                .query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)}).optional().ifPresent(w -> {
                    Map<String, String> all = new HashMap<>(params);
                    all.put("link", properties.publicUrl().resolve("/compte/assistant-ia").toString());
                    outbox.enqueue(user, w[0], template, w[1], all, clock.instant());
                });
    }

    static String euros(long micro) {
        return BigDecimal.valueOf(micro).divide(BigDecimal.valueOf(1_000_000), 2, RoundingMode.HALF_UP).toPlainString()
                .replace('.', ',') + " €";
    }
}
