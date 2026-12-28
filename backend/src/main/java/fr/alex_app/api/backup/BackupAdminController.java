package fr.alex_app.api.backup;

import java.time.Clock;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.Sql;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Backup volume of an account, set by an admin (role ADMIN, enforced in SecurityConfig for /admin/**). */
@RestController
class BackupAdminController {

    /** 10 TiB: a typo guard, far above any offer. */
    static final long MAX_QUOTA = 10L << 40;

    record QuotaRequest(@NotNull @Min(0) @Max(MAX_QUOTA) Long quotaBytes) {
    }

    record Quota(UUID userId, long quotaBytes) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    BackupAdminController(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @PutMapping("/admin/users/{userId}/backup-quota")
    @fr.alex_app.api.security.otp.SensitiveAdminAction("change the backup quota of a user")
    @Transactional
    Quota setQuota(@PathVariable UUID userId, @Valid @RequestBody QuotaRequest body) {
        int updated = jdbc.sql("UPDATE app_user SET backup_quota_bytes = :q, updated_at = :now WHERE id = :id")
                .param("q", body.quotaBytes()).param("now", Sql.ts(clock.instant())).param("id", userId).update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such user.");
        }
        return new Quota(userId, body.quotaBytes());
    }
}
