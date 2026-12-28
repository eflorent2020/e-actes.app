-- Model router, metering (CONCEPTION-model-router.md §7, §8, §10, §13): the request log (metadata only, never a
-- prompt nor an answer), the periods with their included credits, the per-key sub-budgets, the alerts sent.

CREATE TABLE llm_usage_period (
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    period_start timestamptz NOT NULL,
    period_end timestamptz NOT NULL,
    source text NOT NULL CHECK (source IN ('CALENDAR', 'SUBSCRIPTION')),
    plan_id uuid REFERENCES llm_plan(id) ON DELETE SET NULL,
    allowance_micro_eur bigint NOT NULL CHECK (allowance_micro_eur >= 0),
    spent_micro_eur bigint NOT NULL DEFAULT 0 CHECK (spent_micro_eur >= 0),
    allowance_spent_micro_eur bigint NOT NULL DEFAULT 0 CHECK (allowance_spent_micro_eur >= 0),
    cost_micro_eur bigint NOT NULL DEFAULT 0 CHECK (cost_micro_eur >= 0),
    reserved_micro_eur bigint NOT NULL DEFAULT 0 CHECK (reserved_micro_eur >= 0),
    requests integer NOT NULL DEFAULT 0,
    input_tokens bigint NOT NULL DEFAULT 0,
    cached_input_tokens bigint NOT NULL DEFAULT 0,
    output_tokens bigint NOT NULL DEFAULT 0,
    reasoning_tokens bigint NOT NULL DEFAULT 0,
    closed_at timestamptz,
    PRIMARY KEY (user_id, period_start),
    CHECK (period_end > period_start)
);

CREATE TABLE llm_key_usage_period (
    api_key_id uuid NOT NULL REFERENCES llm_api_key(id) ON DELETE CASCADE,
    period_start timestamptz NOT NULL,
    spent_micro_eur bigint NOT NULL DEFAULT 0,
    reserved_micro_eur bigint NOT NULL DEFAULT 0,
    PRIMARY KEY (api_key_id, period_start)
);

CREATE TABLE llm_usage (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    api_key_id uuid REFERENCES llm_api_key(id) ON DELETE SET NULL,
    kind text NOT NULL DEFAULT 'CLIENT' CHECK (kind IN ('CLIENT', 'ADMIN_TEST')),
    period_start timestamptz NOT NULL,
    requested_route text,
    model_id uuid REFERENCES llm_model(id) ON DELETE SET NULL,
    route_id text,
    provider_id uuid REFERENCES llm_provider(id) ON DELETE SET NULL,
    provider_key_id uuid REFERENCES llm_provider_key(id) ON DELETE SET NULL,
    region text,
    upstream_model text,
    reasoning_effort text,
    status text NOT NULL CHECK (status IN ('PENDING', 'DONE', 'FAILED', 'ESTIMATED')),
    stream boolean NOT NULL,
    reserved_micro_eur bigint NOT NULL,
    allowance_reserved_micro_eur bigint NOT NULL DEFAULT 0,
    cost_micro_eur bigint,
    billed_micro_eur bigint,
    margin_bp integer,
    plan_factor_bp integer,
    price_currency text,
    fx_rate_micro bigint,
    input_tokens bigint,
    cached_input_tokens bigint,
    output_tokens bigint,
    reasoning_tokens bigint,
    attempts smallint,
    failover_reason text,
    upstream_status integer,
    latency_first_byte_ms integer,
    duration_ms integer,
    error_code text,
    created_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz
);
CREATE INDEX llm_usage_user_created ON llm_usage (user_id, created_at DESC);
CREATE INDEX llm_usage_pending ON llm_usage (created_at) WHERE status = 'PENDING';
CREATE INDEX llm_usage_created ON llm_usage (created_at);

CREATE TABLE llm_alert (
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    period_start timestamptz NOT NULL,
    threshold integer NOT NULL,
    sent_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, period_start, threshold)
);

CREATE TABLE llm_ops_alert (
    kind text NOT NULL CHECK (kind IN ('ADMIN_SPEND', 'ROUTE_DOWN', 'NO_ROUTE', 'KEY_REJECTED')),
    subject text NOT NULL,
    sent_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (kind, subject, sent_at)
);
CREATE INDEX llm_ops_alert_recent ON llm_ops_alert (kind, subject, sent_at DESC);

ALTER TABLE email_outbox DROP CONSTRAINT email_outbox_template;
ALTER TABLE email_outbox ADD CONSTRAINT email_outbox_template CHECK (template = ANY (ARRAY[
    'VERIFY_EMAIL', 'ALREADY_REGISTERED', 'RESET_PASSWORD', 'PASSWORD_CHANGED', 'CONFIRM_DELETION', 'ACCOUNT_DELETED',
    'DEVICE_REVOKED', 'BACKUP_QUOTA_80', 'BACKUP_QUOTA_FULL', 'BACKUP_DEVICE_LATE', 'BACKUP_QUARANTINE',
    'BACKUP_ROLLBACK', 'BACKUP_VAULT_REPLACED', 'BACKUP_MASS_DELETE', 'OPS_DB_BACKUP_MISSING',
    'ADMIN_OTP_ENABLED', 'ADMIN_OTP_RESET', 'ADMIN_OTP_RECOVERY_USED', 'ADMIN_OTP_FAILURES',
    'ADMIN_SENSITIVE_ACTION', 'LLM_KEY_CREATED', 'LLM_OFFER_GRANTED', 'LLM_ACCESS_ENDED',
    'LLM_BUDGET_THRESHOLD', 'LLM_BUDGET_REACHED', 'LLM_ADMIN_SPEND', 'LLM_ADMIN_ROUTE_DOWN', 'LLM_ADMIN_NO_ROUTE',
    'LLM_ADMIN_PROVIDER_KEY_REJECTED']::text[]));
