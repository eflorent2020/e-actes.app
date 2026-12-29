package fr.alex_app.api.mail;

import static fr.alex_app.api.common.Sql.ts;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.util.JSONObjectUtils;

/**
 * Queues an email in alex.email_outbox, inside the caller's transaction: a rolled-back change sends nothing, and
 * a mail provider outage loses nothing (OutboxWorker retries).
 */
@Component
public class Outbox {

    public enum Template {
        VERIFY_EMAIL, ALREADY_REGISTERED, RESET_PASSWORD, PASSWORD_CHANGED, CONFIRM_DELETION, ACCOUNT_DELETED, DEVICE_REVOKED,
        BACKUP_QUOTA_80, BACKUP_QUOTA_FULL, BACKUP_DEVICE_LATE, BACKUP_QUARANTINE, BACKUP_ROLLBACK, BACKUP_VAULT_REPLACED,
        BACKUP_MASS_DELETE, OPS_DB_BACKUP_MISSING,
        ADMIN_OTP_ENABLED, ADMIN_OTP_RESET, ADMIN_OTP_RECOVERY_USED, ADMIN_OTP_FAILURES, ADMIN_SENSITIVE_ACTION,
        LLM_KEY_CREATED, LLM_OFFER_GRANTED, LLM_ACCESS_ENDED, LLM_BUDGET_THRESHOLD, LLM_BUDGET_REACHED, LLM_ADMIN_SPEND,
        LLM_ADMIN_ROUTE_DOWN, LLM_ADMIN_NO_ROUTE, LLM_ADMIN_PROVIDER_KEY_REJECTED,
        BILLING_ORDER_PAID, BILLING_PAYMENT_FAILED, BILLING_PAYMENT_ACTION_REQUIRED, BILLING_TRIAL_STARTED,
        BILLING_TRIAL_ENDING, BILLING_TRIAL_CONVERTED, BILLING_SUBSCRIPTION_STARTED, BILLING_SUBSCRIPTION_RENEWED,
        BILLING_SUBSCRIPTION_PAST_DUE, BILLING_SUBSCRIPTION_ENDED, BILLING_PLAN_CHANGE_SCHEDULED,
        BILLING_SUBSCRIPTION_PRICE_CHANGE, BILLING_REFUND_ISSUED, BILLING_INVOICE_ISSUED, BILLING_ADMIN_PAYMENT_ANOMALY,
        BILLING_ADMIN_DISPUTE, BILLING_ADMIN_FULFILLMENT_FAILED, BACKUP_RETENTION_STARTED, BACKUP_RETENTION_ENDING,
        BACKUP_ERASED, LLM_CREDITS_ADDED, LLM_CREDITS_EXPIRING, LLM_WALLET_LOW, LLM_ALLOWANCE_USED,
        LLM_ADMIN_LEDGER_MISMATCH, BILLING_SUBSCRIPTION_CANCEL_SCHEDULED, BILLING_SUBSCRIPTION_CANCEL_REVOKED,
        ASSISTANCE_REQUESTED
    }

    private final JdbcClient jdbc;

    public Outbox(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(UUID userId, String recipient, Template template, String locale, Map<String, String> params,
            Instant now) {
        jdbc.sql("""
                INSERT INTO email_outbox (user_id, recipient, template, locale, params, next_attempt_at, created_at)
                VALUES (:user, :to, :template, :locale, CAST(:params AS jsonb), :now, :now)""")
                .param("user", userId).param("to", recipient).param("template", template.name())
                .param("locale", locale).param("params", JSONObjectUtils.toJSONString(Map.copyOf(params)))
                .param("now", ts(now)).update();
    }
}
