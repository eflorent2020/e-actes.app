-- Account billing (CONCEPTION-facturation.md §F2–F4, F16 "V4"): the catalogue (no payment yet), the rights that
-- carry the managed roles, and the model router's API keys (CONCEPTION-model-router.md §9.4, §9.5, §9.6, §19.3).

ALTER TABLE app_user DROP CONSTRAINT app_user_roles_known;
ALTER TABLE app_user ADD CONSTRAINT app_user_roles_known
    CHECK (roles <@ ARRAY['USER', 'ADMIN', 'CUSTOMER', 'FREEBIE', 'BACKUP_BETA', 'LLM_ROUTER']::text[]);

CREATE TABLE billing_product (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE CHECK (code ~ '^[a-z0-9][a-z0-9-]{1,63}$'),
    display_name text NOT NULL,
    description text,
    kind text NOT NULL CHECK (kind IN ('SUBSCRIPTION', 'ONE_OFF')),
    family text NOT NULL CHECK (family ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    tier integer NOT NULL DEFAULT 1 CHECK (tier > 0),
    fulfillments text[] NOT NULL CHECK (cardinality(fulfillments) > 0),
    grants_roles text[] NOT NULL DEFAULT '{}',
    config jsonb NOT NULL DEFAULT '{}'::jsonb,
    eligible_roles text[] NOT NULL DEFAULT '{}',
    purchasable boolean NOT NULL DEFAULT false,
    active boolean NOT NULL DEFAULT false,
    sort_order integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (('ROLE' = ANY (fulfillments)) = (cardinality(grants_roles) > 0))
);

CREATE TABLE billing_price (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    product_id uuid NOT NULL REFERENCES billing_product(id),
    amount_ht_cents integer NOT NULL CHECK (amount_ht_cents >= 0),
    vat_rate_bp integer NOT NULL DEFAULT 2000 CHECK (vat_rate_bp BETWEEN 0 AND 10000),
    currency text NOT NULL DEFAULT 'EUR' CHECK (currency = 'EUR'),
    billing_interval text NOT NULL CHECK (billing_interval IN ('NONE', 'MONTH', 'YEAR')),
    external_price_ref text,
    trial_days integer NOT NULL DEFAULT 0 CHECK (trial_days BETWEEN 0 AND 365),
    trial_requires_payment_method boolean NOT NULL DEFAULT true,
    active boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (billing_interval <> 'NONE' OR trial_days = 0)
);
CREATE UNIQUE INDEX billing_price_one_active ON billing_price (product_id, billing_interval) WHERE active;

CREATE TABLE managed_role (
    role text PRIMARY KEY,
    on_removal text NOT NULL CHECK (on_removal IN ('KEEP_DEVICES', 'REVOKE_DEVICES'))
);
INSERT INTO managed_role VALUES ('LLM_ROUTER', 'KEEP_DEVICES'), ('CUSTOMER', 'REVOKE_DEVICES');

CREATE TABLE entitlement (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    role text NOT NULL REFERENCES managed_role(role),
    product_id uuid NOT NULL REFERENCES billing_product(id),
    source text NOT NULL CHECK (source IN ('SUBSCRIPTION', 'ADMIN')),
    subscription_id uuid,                        -- FK added with billing_subscription
    valid_from timestamptz NOT NULL DEFAULT now(),
    valid_until timestamptz,
    ended_at timestamptz,
    granted_by uuid REFERENCES app_user(id) ON DELETE SET NULL,
    reason text,
    grant_group uuid NOT NULL DEFAULT gen_random_uuid(),   -- the rows of one grant (one per role of the product)
    CHECK ((source = 'SUBSCRIPTION') = (subscription_id IS NOT NULL)),
    CHECK (source <> 'ADMIN' OR reason IS NOT NULL)
);
CREATE INDEX entitlement_live ON entitlement (user_id) WHERE ended_at IS NULL;

-- The AI plan given away by an admin (§9.6), and the products that carry the rights granted by hand.
INSERT INTO llm_plan (code, display_name, monthly_budget_micro_eur, requests_per_minute, concurrent_streams,
                      max_request_bytes, eu_only)
VALUES ('offert', 'IA offerte', 0, 20, 2, 1048576, true);

INSERT INTO billing_product (code, display_name, kind, family, fulfillments, grants_roles, config, active)
VALUES ('ia-offert', 'Assistant IA offert', 'SUBSCRIPTION', 'LLM_GIFT', '{ROLE,LLM_ALLOWANCE}', '{LLM_ROUTER}',
        '{"llm_plan": "offert"}', true),
       ('cabinet-historique', 'Accès cabinet (historique)', 'SUBSCRIPTION', 'BASE', '{ROLE}', '{CUSTOMER}', '{}', true);

-- Existing customers keep their access: CUSTOMER is managed from now on (CONCEPTION-facturation.md §F4).
INSERT INTO entitlement (user_id, role, product_id, source, reason)
SELECT u.id, 'CUSTOMER', p.id, 'ADMIN', 'historique (avant les abonnements)'
FROM app_user u CROSS JOIN billing_product p
WHERE p.code = 'cabinet-historique' AND 'CUSTOMER' = ANY (u.roles);

CREATE TABLE llm_user_limit (
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    monthly_budget_micro_eur bigint CHECK (monthly_budget_micro_eur >= 0),
    requests_per_minute integer CHECK (requests_per_minute > 0),
    concurrent_streams integer CHECK (concurrent_streams > 0),
    eu_only boolean,
    suspended boolean NOT NULL DEFAULT false,
    alerts_opt_out boolean NOT NULL DEFAULT false,
    note text,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_api_key (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    name text NOT NULL CHECK (length(name) BETWEEN 1 AND 64),
    key_hash bytea NOT NULL UNIQUE CHECK (octet_length(key_hash) = 32),
    key_prefix text NOT NULL,
    kind text NOT NULL CHECK (kind IN ('PERSONAL', 'DEVICE')),
    grant_id uuid REFERENCES oauth_grant(id) ON DELETE CASCADE,
    replaces_id uuid REFERENCES llm_api_key(id) ON DELETE SET NULL,
    monthly_budget_micro_eur bigint CHECK (monthly_budget_micro_eur >= 0),
    allowed_routes text[],
    created_at timestamptz NOT NULL DEFAULT now(),
    last_used_at timestamptz,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    revoked_reason text CHECK (revoked_reason IN ('USER', 'ADMIN', 'ACCOUNT_DELETED', 'DEVICE_REVOKED', 'ROTATED')),
    CHECK ((kind = 'DEVICE') = (grant_id IS NOT NULL))
);
CREATE INDEX llm_api_key_user ON llm_api_key (user_id) WHERE revoked_at IS NULL;
CREATE INDEX llm_api_key_grant ON llm_api_key (grant_id) WHERE revoked_at IS NULL;

ALTER TABLE oauth_grant DROP CONSTRAINT oauth_grant_resources;
ALTER TABLE oauth_grant ADD CONSTRAINT oauth_grant_resources CHECK (cardinality(resources) > 0 AND resources <@ ARRAY[
    'https://ocr.alex-app.fr', 'https://mcp.alex-app.fr', 'https://api.alex-app.fr/backup',
    'https://api.alex-app.fr/account', 'https://api.alex-app.fr/llm']::text[]);

ALTER TABLE email_outbox DROP CONSTRAINT email_outbox_template;
ALTER TABLE email_outbox ADD CONSTRAINT email_outbox_template CHECK (template = ANY (ARRAY[
    'VERIFY_EMAIL', 'ALREADY_REGISTERED', 'RESET_PASSWORD', 'PASSWORD_CHANGED', 'CONFIRM_DELETION', 'ACCOUNT_DELETED',
    'DEVICE_REVOKED', 'BACKUP_QUOTA_80', 'BACKUP_QUOTA_FULL', 'BACKUP_DEVICE_LATE', 'BACKUP_QUARANTINE',
    'BACKUP_ROLLBACK', 'BACKUP_VAULT_REPLACED', 'BACKUP_MASS_DELETE', 'OPS_DB_BACKUP_MISSING',
    'ADMIN_OTP_ENABLED', 'ADMIN_OTP_RESET', 'ADMIN_OTP_RECOVERY_USED', 'ADMIN_OTP_FAILURES',
    'ADMIN_SENSITIVE_ACTION', 'LLM_KEY_CREATED', 'LLM_OFFER_GRANTED', 'LLM_ACCESS_ENDED']::text[]));
