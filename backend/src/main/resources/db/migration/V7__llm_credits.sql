-- AI credits (CONCEPTION-model-router.md §20): dated lots (bought, given, compensation), the wallet locked by the
-- reservations, and an append-only ledger. Included credits stay on llm_usage_period (one period per subscription
-- period, or per calendar month for an admin's access).

CREATE TABLE llm_credit_lot (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    source text NOT NULL CHECK (source IN ('PURCHASE', 'ADMIN_GRANT', 'COMPENSATION')),
    order_id uuid UNIQUE REFERENCES billing_order(id),
    credits_micro_eur bigint NOT NULL CHECK (credits_micro_eur > 0),
    remaining_micro_eur bigint NOT NULL CHECK (remaining_micro_eur >= 0),
    frozen boolean NOT NULL DEFAULT false,
    expires_at timestamptz NOT NULL,
    expiry_notified_at timestamptz,
    low_notified_at timestamptz,
    created_by uuid REFERENCES app_user(id) ON DELETE SET NULL,
    reason text,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK ((source = 'PURCHASE') = (order_id IS NOT NULL)),
    CHECK (remaining_micro_eur <= credits_micro_eur)
);
CREATE INDEX llm_credit_lot_spendable ON llm_credit_lot (user_id, expires_at) WHERE remaining_micro_eur > 0;

CREATE TABLE llm_wallet (
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    available_micro_eur bigint NOT NULL DEFAULT 0,       -- negative after a refund forced beyond what remained
    reserved_micro_eur bigint NOT NULL DEFAULT 0 CHECK (reserved_micro_eur >= 0),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_credit_movement (
    id bigserial PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    lot_id uuid REFERENCES llm_credit_lot(id),
    kind text NOT NULL CHECK (kind IN ('GRANT', 'CONSUME', 'EXPIRE', 'REFUND', 'DISPUTE_LOST', 'ADJUST')),
    amount_micro_eur bigint NOT NULL CHECK (amount_micro_eur <> 0),
    usage_id uuid,                                       -- no FK: the request log is purged (§13)
    order_id uuid REFERENCES billing_order(id),
    actor_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    reason text,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (kind <> 'GRANT' OR (amount_micro_eur > 0 AND lot_id IS NOT NULL)),
    CHECK (kind IN ('GRANT', 'ADJUST') OR amount_micro_eur < 0)
);
CREATE INDEX llm_credit_movement_user ON llm_credit_movement (user_id, id DESC);

-- The ledger is append-only.
CREATE FUNCTION llm_credit_movement_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'the credit ledger is append-only';
END $$;
CREATE TRIGGER llm_credit_movement_append_only BEFORE UPDATE OR DELETE ON llm_credit_movement
    FOR EACH ROW WHEN (pg_trigger_depth() = 0) EXECUTE FUNCTION llm_credit_movement_append_only();

CREATE TABLE llm_auto_recharge (                         -- planned, not in V1
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    enabled boolean NOT NULL DEFAULT false,
    threshold_micro_eur bigint NOT NULL,
    product_id uuid NOT NULL REFERENCES billing_product(id),
    max_per_month integer NOT NULL DEFAULT 2,
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- What a request reserved on the wallet (the included part is allowance_reserved_micro_eur).
ALTER TABLE llm_usage ADD COLUMN wallet_reserved_micro_eur bigint NOT NULL DEFAULT 0;
ALTER TABLE llm_usage ADD COLUMN wallet_spent_micro_eur bigint NOT NULL DEFAULT 0;
-- The calendar month of the key's own budget (the account's period may follow a subscription).
ALTER TABLE llm_usage ADD COLUMN key_period_start timestamptz;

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
    'LLM_ADMIN_LEDGER_MISMATCH']::text[]));
