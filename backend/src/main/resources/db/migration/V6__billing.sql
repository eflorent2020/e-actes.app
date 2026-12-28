-- Account billing with payments (CONCEPTION-facturation.md §F5–F12, F16 "V6"): orders, subscriptions (trial,
-- levels), the payment provider's customers and events, the seller's identity, invoices and credit notes issued by
-- alex-app.fr (Factur-X, immutable), the e-invoicing platform, and the backup kept 30 days after a subscription.

CREATE TABLE payment_customer (
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    external_id text NOT NULL,
    billing_synced_at timestamptz,
    PRIMARY KEY (user_id, provider),
    UNIQUE (provider, external_id)
);

CREATE TABLE customer_sync_queue (
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    requested_at timestamptz NOT NULL DEFAULT now(),
    attempts integer NOT NULL DEFAULT 0,
    last_error text
);

CREATE TABLE billing_order (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    product_id uuid NOT NULL REFERENCES billing_product(id),
    price_id uuid NOT NULL REFERENCES billing_price(id),
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    status text NOT NULL CHECK (status IN ('CREATED', 'PENDING_PAYMENT', 'PAID', 'FAILED', 'EXPIRED',
                                           'PARTIALLY_REFUNDED', 'REFUNDED', 'DISPUTED')),
    amount_ht_cents integer NOT NULL,
    vat_cents integer NOT NULL,
    total_cents integer NOT NULL,
    currency text NOT NULL DEFAULT 'EUR',
    product_snapshot jsonb NOT NULL,
    buyer_snapshot jsonb NOT NULL,
    external_checkout_id text UNIQUE,
    external_payment_id text UNIQUE,
    checkout_expires_at timestamptz,
    refunded_cents integer NOT NULL DEFAULT 0 CHECK (refunded_cents >= 0),
    refund_force boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    paid_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (total_cents = amount_ht_cents + vat_cents),
    CHECK (refunded_cents <= total_cents)
);
CREATE INDEX billing_order_user ON billing_order (user_id, created_at DESC);

CREATE TABLE billing_subscription (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    product_id uuid NOT NULL REFERENCES billing_product(id),
    price_id uuid NOT NULL REFERENCES billing_price(id),
    family text NOT NULL,
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    external_checkout_id text UNIQUE,
    external_id text UNIQUE,
    status text NOT NULL CHECK (status IN ('INCOMPLETE', 'TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED')),
    trial_end timestamptz,
    trial_reminded_at timestamptz,
    current_period_start timestamptz,
    current_period_end timestamptz,
    cancel_at_period_end boolean NOT NULL DEFAULT false,
    pending_price_id uuid REFERENCES billing_price(id),
    pending_change_at timestamptz,
    payment_processing boolean NOT NULL DEFAULT false,
    grace_until timestamptz,
    buyer_snapshot jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX billing_subscription_one_live_per_family
    ON billing_subscription (user_id, family) WHERE status <> 'CANCELED';

ALTER TABLE entitlement ADD FOREIGN KEY (subscription_id) REFERENCES billing_subscription(id);

CREATE TABLE trial_usage (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    siren text NOT NULL CHECK (siren ~ '^[0-9]{9}$'),
    family text NOT NULL,
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    subscription_id uuid REFERENCES billing_subscription(id),
    started_at timestamptz NOT NULL DEFAULT now(),
    reset_by uuid REFERENCES app_user(id) ON DELETE SET NULL,
    reset_reason text,
    reset_at timestamptz
);
CREATE UNIQUE INDEX trial_usage_one ON trial_usage (siren, family) WHERE reset_at IS NULL;

CREATE TABLE billing_seller (
    id serial PRIMARY KEY,
    valid_from timestamptz NOT NULL UNIQUE,
    legal_name text NOT NULL,
    legal_form text NOT NULL,
    share_capital text,
    address text NOT NULL,
    siren text NOT NULL CHECK (siren ~ '^[0-9]{9}$'),
    siret text CHECK (siret IS NULL OR siret ~ '^[0-9]{14}$'),
    rcs text,
    vat_number text,
    vat_regime text NOT NULL CHECK (vat_regime IN ('STANDARD', 'FRANCHISE')),
    vat_on_debits boolean NOT NULL DEFAULT false,
    late_payment_terms text NOT NULL,
    contact_email text NOT NULL,
    created_by uuid REFERENCES app_user(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE invoice_sequence (
    series text NOT NULL CHECK (series IN ('F', 'AV')),
    year integer NOT NULL,
    last_number integer NOT NULL DEFAULT 0,
    PRIMARY KEY (series, year)
);

CREATE TABLE invoice (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    number text NOT NULL UNIQUE,
    kind text NOT NULL CHECK (kind IN ('INVOICE', 'CREDIT_NOTE')),
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    order_id uuid REFERENCES billing_order(id),
    subscription_id uuid REFERENCES billing_subscription(id),
    corrects_invoice_id uuid REFERENCES invoice(id),
    seller_id integer NOT NULL REFERENCES billing_seller(id),
    buyer_snapshot jsonb NOT NULL,
    lines jsonb NOT NULL,
    operation_category text NOT NULL DEFAULT 'SERVICES',
    total_ht_cents integer NOT NULL,
    total_vat_cents integer NOT NULL,
    total_ttc_cents integer NOT NULL,
    vat_mention text,
    issued_at timestamptz NOT NULL,
    paid_at timestamptz,
    period_start timestamptz,
    period_end timestamptz,
    pdf bytea NOT NULL,
    pdf_sha256 bytea NOT NULL CHECK (octet_length(pdf_sha256) = 32),
    einvoice_status text NOT NULL DEFAULT 'NOT_REQUIRED'
        CHECK (einvoice_status IN ('NOT_REQUIRED', 'PENDING', 'SENT', 'ACCEPTED', 'REJECTED')),
    einvoice_ref text,
    CHECK (total_ttc_cents = total_ht_cents + total_vat_cents),
    CHECK ((kind = 'CREDIT_NOTE') = (corrects_invoice_id IS NOT NULL)),
    CHECK (num_nonnulls(order_id, subscription_id) = 1)
);
CREATE INDEX invoice_user ON invoice (user_id, issued_at DESC);

-- An invoice never changes once issued (only its e-invoicing state and, at an account's deletion, its owner link),
-- and is never deleted.
CREATE FUNCTION invoice_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'an invoice is never deleted';
    END IF;
    IF (NEW.number, NEW.kind, NEW.order_id, NEW.subscription_id, NEW.corrects_invoice_id, NEW.seller_id,
        NEW.buyer_snapshot, NEW.lines, NEW.total_ht_cents, NEW.total_vat_cents, NEW.total_ttc_cents, NEW.vat_mention,
        NEW.issued_at, NEW.paid_at, NEW.period_start, NEW.period_end, NEW.pdf, NEW.pdf_sha256)
       IS DISTINCT FROM
       (OLD.number, OLD.kind, OLD.order_id, OLD.subscription_id, OLD.corrects_invoice_id, OLD.seller_id,
        OLD.buyer_snapshot, OLD.lines, OLD.total_ht_cents, OLD.total_vat_cents, OLD.total_ttc_cents, OLD.vat_mention,
        OLD.issued_at, OLD.paid_at, OLD.period_start, OLD.period_end, OLD.pdf, OLD.pdf_sha256) THEN
        RAISE EXCEPTION 'an invoice is immutable';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER invoice_immutable BEFORE UPDATE OR DELETE ON invoice FOR EACH ROW EXECUTE FUNCTION invoice_immutable();

CREATE TABLE payment_event (
    provider text NOT NULL,
    event_id text NOT NULL,
    type text NOT NULL,
    normalized text,
    received_at timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz,
    status text NOT NULL CHECK (status IN ('RECEIVED', 'PROCESSED', 'IGNORED', 'FAILED')),
    error text,
    payload jsonb NOT NULL,
    PRIMARY KEY (provider, event_id)
);
CREATE INDEX payment_event_received ON payment_event (received_at DESC);

CREATE TABLE einvoicing_platform (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE,
    display_name text NOT NULL,
    api_base_url text NOT NULL CHECK (api_base_url ~ '^https://'),
    mode text NOT NULL CHECK (mode IN ('TEST', 'LIVE')),
    credentials_ciphertext bytea,
    credentials_kid text,
    active boolean NOT NULL DEFAULT false,
    last_test_at timestamptz,
    last_test_result text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (NOT active OR credentials_ciphertext IS NOT NULL)
);
CREATE UNIQUE INDEX einvoicing_platform_one_active ON einvoicing_platform ((true)) WHERE active;

CREATE TABLE backup_retention (
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    ended_at timestamptz NOT NULL,
    purge_after timestamptz NOT NULL,
    reminder_sent_at timestamptz,
    CHECK (purge_after > ended_at)
);

-- The two offers of the sales page and the backup in the base offer (CONCEPTION-facturation.md §F19): prices are
-- set by the admin.
-- (the historical product keeps its manual backup quotas: ROLE only)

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
    'BILLING_SUBSCRIPTION_PAST_DUE', 'BILLING_SUBSCRIPTION_ENDED', 'BILLING_PLAN_CHANGE_SCHEDULED', 'BILLING_SUBSCRIPTION_PRICE_CHANGE',
    'BILLING_REFUND_ISSUED', 'BILLING_INVOICE_ISSUED', 'BILLING_ADMIN_PAYMENT_ANOMALY', 'BILLING_ADMIN_DISPUTE',
    'BILLING_ADMIN_FULFILLMENT_FAILED', 'BACKUP_RETENTION_STARTED', 'BACKUP_RETENTION_ENDING', 'BACKUP_ERASED']::text[]));
