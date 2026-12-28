-- Model router, configuration (CONCEPTION-model-router.md §5, §8.1, §9.1, §20.8): providers and their keys
-- (encrypted), routes with their purchase prices and margin, exchange rates, AI plans (limits only), and the typed
-- runtime settings shared by the whole application.

CREATE TABLE llm_provider (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE CHECK (code ~ '^[a-z0-9][a-z0-9-]{1,63}$'),
    display_name text NOT NULL CHECK (length(display_name) BETWEEN 1 AND 120),
    legal_entity text NOT NULL,
    country text NOT NULL CHECK (country ~ '^[A-Z]{2}$'),
    region text NOT NULL CHECK (region IN ('FR', 'EU', 'US', 'OTHER')),
    data_retention text,
    dialect text NOT NULL DEFAULT 'OPENAI' CHECK (dialect IN ('OPENAI')),
    base_url text NOT NULL CHECK (base_url ~ '^https?://'),
    key_strategy text NOT NULL DEFAULT 'PRIORITY' CHECK (key_strategy IN ('PRIORITY', 'ROUND_ROBIN', 'STICKY')),
    supports_stream_usage boolean NOT NULL DEFAULT true,
    price_currency text NOT NULL DEFAULT 'EUR' CHECK (price_currency IN ('EUR', 'USD')),
    timeout_headers_seconds integer NOT NULL DEFAULT 20 CHECK (timeout_headers_seconds BETWEEN 1 AND 600),
    timeout_first_byte_seconds integer NOT NULL DEFAULT 300 CHECK (timeout_first_byte_seconds BETWEEN 1 AND 900),
    timeout_idle_seconds integer NOT NULL DEFAULT 120 CHECK (timeout_idle_seconds BETWEEN 1 AND 900),
    enabled boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_provider_key (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    provider_id uuid NOT NULL REFERENCES llm_provider(id) ON DELETE CASCADE,
    label text NOT NULL CHECK (length(label) BETWEEN 1 AND 64),
    priority integer NOT NULL CHECK (priority > 0),
    secret_ciphertext bytea NOT NULL,
    secret_kid text NOT NULL,
    secret_last4 text NOT NULL,
    rpm_limit integer CHECK (rpm_limit > 0),
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    rotated_at timestamptz,
    last_used_at timestamptz,
    last_failure_at timestamptz,
    last_failure_code text,
    CONSTRAINT llm_provider_key_priority UNIQUE (provider_id, priority) DEFERRABLE INITIALLY DEFERRED
);

CREATE TABLE llm_plan (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE CHECK (code ~ '^[a-z0-9][a-z0-9-]{1,63}$'),
    display_name text NOT NULL,
    monthly_budget_micro_eur bigint NOT NULL CHECK (monthly_budget_micro_eur >= 0),
    price_factor_bp integer NOT NULL DEFAULT 10000 CHECK (price_factor_bp BETWEEN 5000 AND 20000),
    requests_per_minute integer NOT NULL CHECK (requests_per_minute > 0),
    concurrent_streams integer NOT NULL CHECK (concurrent_streams > 0),
    max_request_bytes integer NOT NULL CHECK (max_request_bytes > 0),
    eu_only boolean NOT NULL DEFAULT true,
    alert_thresholds integer[] NOT NULL DEFAULT '{80,100}'
        CHECK (alert_thresholds <@ ARRAY[50, 75, 80, 90, 95, 100] AND 100 = ANY (alert_thresholds)),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_model (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    route_id text NOT NULL UNIQUE CHECK (route_id ~ '^[a-z0-9][a-z0-9.-]{1,63}$'),
    display_name text NOT NULL,
    description text,
    provider_id uuid NOT NULL REFERENCES llm_provider(id),
    upstream_model text NOT NULL CHECK (length(upstream_model) BETWEEN 1 AND 200),
    recommended_reasoning_effort text,
    allowed_reasoning_efforts text[] NOT NULL DEFAULT '{}',
    max_output_tokens integer NOT NULL CHECK (max_output_tokens > 0),
    context_window integer NOT NULL CHECK (context_window > 0),
    extra_params jsonb NOT NULL DEFAULT '{}'::jsonb,
    cost_input bigint NOT NULL CHECK (cost_input >= 0),
    cost_cached_input bigint NOT NULL CHECK (cost_cached_input >= 0),
    cost_output bigint NOT NULL CHECK (cost_output >= 0),
    margin_bp integer NOT NULL DEFAULT 13000 CHECK (margin_bp >= 10000),
    min_charge_micro_eur bigint NOT NULL DEFAULT 0 CHECK (min_charge_micro_eur >= 0),
    allowed_plans text[] NOT NULL DEFAULT '{}',
    priority integer NOT NULL CHECK (priority > 0),
    failover_target boolean NOT NULL DEFAULT true,
    enabled boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (allowed_reasoning_efforts <@ ARRAY['none', 'minimal', 'low', 'medium', 'high', 'xhigh']),
    CHECK ((cardinality(allowed_reasoning_efforts) = 0) = (recommended_reasoning_effort IS NULL)),
    CHECK (recommended_reasoning_effort IS NULL OR recommended_reasoning_effort = ANY (allowed_reasoning_efforts)),
    CONSTRAINT llm_model_priority_unique UNIQUE (priority) DEFERRABLE INITIALLY DEFERRED
);

CREATE TABLE llm_fx_rate (
    currency text NOT NULL CHECK (currency IN ('USD')),
    valid_from timestamptz NOT NULL,
    eur_per_unit_micro bigint NOT NULL CHECK (eur_per_unit_micro > 0),
    created_by uuid REFERENCES app_user(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (currency, valid_from)
);

CREATE TABLE app_setting (
    key text PRIMARY KEY,
    value jsonb NOT NULL,
    updated_by uuid REFERENCES app_user(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);
