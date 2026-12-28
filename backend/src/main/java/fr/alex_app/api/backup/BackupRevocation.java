package fr.alex_app.api.backup;

import static fr.alex_app.api.common.Sql.ts;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import fr.alex_app.api.config.AlexProperties;
import fr.alex_app.api.mail.Outbox;
import fr.alex_app.api.oauth.GrantRepository;

/**
 * What the revocation of a device does to the backup (plugin's BACKUP-SPEC.md §7.7), in the revoking transaction:
 * its pairings are cancelled; if it held the current key and was revoked by the lawyer or for a sign of theft, the
 * mirror needs a rotation (writes refused until then: nothing new is encrypted with a key the device knows), the
 * event is recorded and the lawyer gets an email (a revocation they did not make shows at once). A device signing
 * out, or the sessions closed after a password change, are not a theft: no rotation.
 */
@Component
public class BackupRevocation {

    static final Set<String> ROTATING = Set.of("USER", "ADMIN", "KEY_MISMATCH", "REFRESH_TOKEN_REUSE", "CODE_REUSE");

    private final JdbcClient jdbc;
    private final BackupRls rls;
    private final Outbox outbox;
    private final AlexProperties properties;
    private final Clock clock;

    public BackupRevocation(JdbcClient jdbc, BackupRls rls, Outbox outbox, AlexProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.rls = rls;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    private record Owner(UUID id, String email, String locale, String device) {
    }

    @EventListener
    @Transactional
    public void revoked(GrantRepository.Revoked e) {
        Owner owner = jdbc.sql("""
                SELECT u.id, u.email, u.locale, g.device_name FROM oauth_grant g JOIN app_user u ON u.id = g.user_id WHERE g.id = :grant""")
                .param("grant", e.grantId())
                .query((rs, n) -> new Owner(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4)))
                .optional().orElse(null);
        if (owner == null) {
            return;
        }
        rls.bind(owner.id());
        Long epoch = jdbc.sql("SELECT epoch FROM backup_vault WHERE user_id = :user").param("user", owner.id())
                .query(Long.class).optional().orElse(null);
        if (epoch == null) {
            return;
        }
        jdbc.sql("""
                UPDATE backup_pairing SET status = 'REFUSED' WHERE user_id = :user AND grant_id = :grant
                AND status IN ('PENDING', 'ACCEPTED', 'CODE_SENT')""").param("user", owner.id()).param("grant", e.grantId()).update();
        boolean held = jdbc.sql("SELECT EXISTS (SELECT 1 FROM backup_device_key WHERE user_id = :user AND epoch = :e AND grant_id = :grant)")
                .param("user", owner.id()).param("e", epoch).param("grant", e.grantId()).query(Boolean.class).single();
        if (!held || !ROTATING.contains(e.reason())) {
            return;
        }
        Instant now = clock.instant();
        jdbc.sql("UPDATE backup_vault SET rotation_required = true WHERE user_id = :user").param("user", owner.id()).update();
        jdbc.sql("""
                INSERT INTO backup_event (user_id, kind, grant_id, detail, created_at)
                VALUES (:user, 'DEVICE_REVOKED', :grant, CAST(:d AS jsonb), :now)""")
                .param("user", owner.id()).param("grant", e.grantId()).param("d", "{\"wipe\":" + e.wipe() + "}").param("now", ts(now)).update();
        URI base = properties.publicUrl();
        outbox.enqueue(owner.id(), owner.email(), Outbox.Template.DEVICE_REVOKED, owner.locale(),
                Map.of("link", UriComponentsBuilder.fromUri(base).path("/compte/appareils").build().toUriString()), now);
    }
}
