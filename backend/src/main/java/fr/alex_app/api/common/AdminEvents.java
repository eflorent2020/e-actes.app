package fr.alex_app.api.common;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.util.JSONObjectUtils;

import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.mail.Outbox.Template;

/**
 * The administrators' audit trail (alex.admin_event: who, what, when; never a secret) and the emails sent to every
 * administrator. Called inside the caller's transaction.
 */
@Component
public class AdminEvents {

    public record Admin(UUID id, String email, String locale) {
    }

    private final JdbcClient jdbc;
    private final Outbox outbox;

    public AdminEvents(JdbcClient jdbc, Outbox outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    public void record(UUID adminId, String target, String action, Map<String, ?> detail, Instant now) {
        jdbc.sql("""
                INSERT INTO admin_event (admin_id, target, action, detail, created_at)
                VALUES (:admin, :target, :action, CAST(:detail AS jsonb), :now)""")
                .param("admin", adminId).param("target", target).param("action", action)
                .param("detail", JSONObjectUtils.toJSONString(Map.copyOf(detail))).param("now", ts(now)).update();
    }

    public List<Admin> admins() {
        return jdbc.sql("SELECT id, email, locale FROM app_user WHERE 'ADMIN' = ANY (roles) AND email_verified_at IS NOT NULL")
                .query((rs, n) -> new Admin(rs.getObject("id", UUID.class), rs.getString("email"),
                        rs.getString("locale")))
                .list();
    }

    public void emailAdmins(Template template, Map<String, String> params, Instant now) {
        for (Admin a : admins()) {
            outbox.enqueue(a.id(), a.email(), template, a.locale(), params, now);
        }
    }
}
