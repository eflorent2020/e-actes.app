-- Remote assistance (RustDesk, self-hosted on the API's host): a customer asks for a session from the account,
-- with their RustDesk ID and an explicit consent; an administrator connects from the console. Each request is kept
-- (who, when, who connected, when it ended): the trace of every look at a customer's screen.
CREATE TABLE assistance_request (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    rustdesk_id text NOT NULL,
    reason text NOT NULL,
    consented_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    cancelled_at timestamptz,
    started_at timestamptz,
    started_by uuid REFERENCES app_user (id) ON DELETE SET NULL,
    ended_at timestamptz,
    CONSTRAINT assistance_request_rustdesk_id CHECK (rustdesk_id ~ '^[A-Za-z0-9_-]{6,16}$'),
    CONSTRAINT assistance_request_reason CHECK (length(btrim(reason)) BETWEEN 1 AND 500)
);
CREATE INDEX assistance_request_user ON assistance_request (user_id, created_at DESC);
CREATE INDEX assistance_request_created ON assistance_request (created_at DESC);

-- The administrators are told of each new request.
ALTER TABLE email_outbox DROP CONSTRAINT email_outbox_template;
ALTER TABLE email_outbox ADD CONSTRAINT email_outbox_template CHECK (template = ANY (ARRAY[
    'VERIFY_EMAIL', 'ALREADY_REGISTERED', 'RESET_PASSWORD', 'PASSWORD_CHANGED', 'CONFIRM_DELETION', 'ACCOUNT_DELETED',
    'DEVICE_REVOKED', 'BACKUP_QUOTA_80', 'BACKUP_QUOTA_FULL', 'BACKUP_DEVICE_LATE', 'BACKUP_QUARANTINE',
    'BACKUP_ROLLBACK', 'BACKUP_VAULT_REPLACED', 'BACKUP_MASS_DELETE', 'OPS_DB_BACKUP_MISSING',
    'ADMIN_OTP_ENABLED', 'ADMIN_OTP_RESET', 'ADMIN_OTP_RECOVERY_USED', 'ADMIN_OTP_FAILURES',
    'ADMIN_SENSITIVE_ACTION', 'LLM_KEY_CREATED', 'LLM_OFFER_GRANTED', 'LLM_ACCESS_ENDED',
    'LLM_BUDGET_THRESHOLD', 'LLM_BUDGET_REACHED', 'LLM_ADMIN_SPEND', 'LLM_ADMIN_ROUTE_DOWN', 'LLM_ADMIN_NO_ROUTE',
    'LLM_ADMIN_PROVIDER_KEY_REJECTED',
    'BILLING_ORDER_PAID', 'BILLING_PAYMENT_FAILED', 'BILLING_PAYMENT_ACTION_REQUIRED', 'BILLING_TRIAL_STARTED',
    'BILLING_TRIAL_ENDING', 'BILLING_TRIAL_CONVERTED', 'BILLING_SUBSCRIPTION_STARTED', 'BILLING_SUBSCRIPTION_RENEWED',
    'BILLING_SUBSCRIPTION_PAST_DUE', 'BILLING_SUBSCRIPTION_ENDED', 'BILLING_PLAN_CHANGE_SCHEDULED',
    'BILLING_SUBSCRIPTION_PRICE_CHANGE', 'BILLING_REFUND_ISSUED', 'BILLING_INVOICE_ISSUED',
    'BILLING_ADMIN_PAYMENT_ANOMALY', 'BILLING_ADMIN_DISPUTE', 'BILLING_ADMIN_FULFILLMENT_FAILED',
    'BACKUP_RETENTION_STARTED', 'BACKUP_RETENTION_ENDING', 'BACKUP_ERASED',
    'LLM_CREDITS_ADDED', 'LLM_CREDITS_EXPIRING', 'LLM_WALLET_LOW', 'LLM_ALLOWANCE_USED',
    'LLM_ADMIN_LEDGER_MISMATCH',
    'BILLING_SUBSCRIPTION_CANCEL_SCHEDULED', 'BILLING_SUBSCRIPTION_CANCEL_REVOKED',
    'ASSISTANCE_REQUESTED']::text[]));
