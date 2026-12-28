package fr.alex_app.api.security.otp;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An admin action that touches money, secrets or access rights (CONCEPTION-admin-otp.md §A5): it needs a step-up
 * (a TOTP code entered less than `alex.admin-mfa.step-up-ttl` ago), is recorded in admin_event and announced to
 * every administrator.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SensitiveAdminAction {

    /** What the email and the audit trail call it, e.g. "change the roles of a user". */
    String value();
}
