-- User accounts, sessions, email outbox, and OAuth for the desktop app (design: openapi.yaml served at /api/openapi.yaml).

-- A person with an account. `app_user` because `user` is a reserved word.
CREATE TABLE app_user (
    id                   uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Trimmed + lower-cased by the application; the CHECK refuses anything else, so the UNIQUE index is
    -- case-insensitive in effect.
    email                text        NOT NULL,
    -- Argon2id, PHC string format ($argon2id$v=19$m=…,t=…,p=…$salt$hash): parameters travel with the hash.
    password_hash        text        NOT NULL,
    roles                text[]      NOT NULL DEFAULT '{USER}',
    locale               text        NOT NULL DEFAULT 'fr',
    email_verified_at    timestamptz,                       -- NULL = not confirmed yet: cannot log in
    terms_accepted_at    timestamptz NOT NULL,
    password_changed_at  timestamptz NOT NULL DEFAULT now(),
    last_login_at        timestamptz,
    failed_login_count   integer     NOT NULL DEFAULT 0,
    locked_until         timestamptz,                       -- set after 5 consecutive failures, for 15 min
    created_at           timestamptz NOT NULL DEFAULT now(),
    updated_at           timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT app_user_email_key UNIQUE (email),
    CONSTRAINT app_user_email_normalized CHECK (email = lower(btrim(email)) AND length(email) BETWEEN 3 AND 254
                                                AND position('@' IN email) > 1),
    -- Roles: a non-empty set of known values that always contains USER. Add a role here and in the API enum.
    -- USER: every account. ADMIN: user administration. CUSTOMER: paying customer. FREEBIE: free access granted
    -- by an admin.
    CONSTRAINT app_user_roles_known CHECK (roles <@ ARRAY['USER', 'ADMIN', 'CUSTOMER', 'FREEBIE']::text[]),
    CONSTRAINT app_user_roles_has_user CHECK ('USER' = ANY (roles)),
    CONSTRAINT app_user_locale CHECK (locale IN ('fr', 'en')),
    CONSTRAINT app_user_failed_login_count CHECK (failed_login_count >= 0)
);
-- Admin listing filtered by role (GET /admin/users?role=ADMIN).
CREATE INDEX app_user_roles_idx ON app_user USING gin (roles);
-- Purge of accounts never confirmed (daily job: older than 7 days).
CREATE INDEX app_user_unverified_idx ON app_user (created_at) WHERE email_verified_at IS NULL;

-- Single-use tokens sent by email. Only the SHA-256 of the token is stored: a database leak does not give
-- usable links. One live token per (user, purpose): issuing a new one consumes the previous ones.
CREATE TABLE user_token (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    purpose      text        NOT NULL,
    token_hash   bytea       NOT NULL,
    expires_at   timestamptz NOT NULL,   -- VERIFY_EMAIL 48 h, RESET_PASSWORD 1 h, DELETE_ACCOUNT 1 h
    consumed_at  timestamptz,
    created_at   timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT user_token_hash_key UNIQUE (token_hash),
    CONSTRAINT user_token_hash_length CHECK (octet_length(token_hash) = 32),
    CONSTRAINT user_token_purpose CHECK (purpose IN ('VERIFY_EMAIL', 'RESET_PASSWORD', 'DELETE_ACCOUNT'))
);
CREATE INDEX user_token_live_idx ON user_token (user_id, purpose) WHERE consumed_at IS NULL;

-- Login sessions (opaque token in the __Host-eactes_session cookie, stored hashed). Sliding 30 days:
-- last_seen_at/expires_at move forward at most once an hour to avoid a write per request.
CREATE TABLE user_session (
    id            bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash    bytea       NOT NULL,
    user_agent    text,                  -- truncated to 256 characters; for a future "your devices" page
    created_at    timestamptz NOT NULL DEFAULT now(),
    last_seen_at  timestamptz NOT NULL DEFAULT now(),
    expires_at    timestamptz NOT NULL,

    CONSTRAINT user_session_hash_key UNIQUE (token_hash),
    CONSTRAINT user_session_hash_length CHECK (octet_length(token_hash) = 32)
);
CREATE INDEX user_session_user_idx ON user_session (user_id);
CREATE INDEX user_session_expires_idx ON user_session (expires_at);

-- Transactional outbox for Resend. The row is written in the same transaction as the change that needs the
-- email (no email for a rolled-back registration, no lost email if Resend is down); a scheduled worker sends
-- due rows with SELECT … FOR UPDATE SKIP LOCKED, POST https://api.resend.com/emails with
-- `Idempotency-Key: eactes-outbox-<id>`, and retries with backoff (1 min, 5 min, 30 min, 2 h, then FAILED).
CREATE TABLE email_outbox (
    id               bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- SET NULL, not CASCADE: the "account deleted" email must survive the deletion of its user.
    user_id          uuid        REFERENCES app_user (id) ON DELETE SET NULL,
    recipient        text        NOT NULL,
    template         text        NOT NULL,
    locale           text        NOT NULL DEFAULT 'fr',
    -- Template variables, e.g. {"link": "https://www.e-actes.app/compte/confirmer?token=…"}. A live link is a
    -- credential: params are cleared as soon as the email is sent.
    params           jsonb       NOT NULL DEFAULT '{}',
    status           text        NOT NULL DEFAULT 'PENDING',
    attempts         integer     NOT NULL DEFAULT 0,
    next_attempt_at  timestamptz NOT NULL DEFAULT now(),
    resend_id        text,                  -- id returned by Resend, for support and future bounce webhooks
    last_error       text,
    created_at       timestamptz NOT NULL DEFAULT now(),
    sent_at          timestamptz,

    CONSTRAINT email_outbox_template CHECK (template IN (
        'VERIFY_EMAIL', 'ALREADY_REGISTERED', 'RESET_PASSWORD', 'PASSWORD_CHANGED',
        'CONFIRM_DELETION', 'ACCOUNT_DELETED')),
    CONSTRAINT email_outbox_status CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT email_outbox_locale CHECK (locale IN ('fr', 'en'))
);
CREATE INDEX email_outbox_due_idx ON email_outbox (next_attempt_at) WHERE status = 'PENDING';

-- ===================================================================================================
-- Desktop app (OAuth 2.0 authorization code + PKCE + DPoP). Signing keys are NOT stored: ES256 key pairs are
-- generated in memory at startup and rotated daily; a restart only means clients refresh their 5-minute
-- access tokens. DPoP nonces and the proof replay cache (jti) are in memory too.
-- ===================================================================================================

-- One approved installation of the desktop app ("connected device"). Every refresh token belongs to one
-- grant, and revoking the grant revokes them all at once.
CREATE TABLE oauth_grant (
    id             uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    client_id      text        NOT NULL,
    device_name    text        NOT NULL,
    -- RFC 7638 thumbprint of the app's DPoP public key: every refresh must be signed by this key.
    dpop_jkt       text        NOT NULL,
    resources      text[]      NOT NULL,          -- approved audiences, e.g. {https://ocr.e-actes.app}
    scopes         text[]      NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),
    last_used_at   timestamptz NOT NULL DEFAULT now(),
    expires_at     timestamptz NOT NULL,          -- absolute: created_at + 90 days, then the user approves again
    revoked_at     timestamptz,
    revoked_reason text,

    CONSTRAINT oauth_grant_client CHECK (client_id IN ('eactes-desktop')),
    CONSTRAINT oauth_grant_jkt CHECK (dpop_jkt ~ '^[A-Za-z0-9_-]{43}$'),
    CONSTRAINT oauth_grant_resources CHECK (cardinality(resources) > 0
        AND resources <@ ARRAY['https://ocr.e-actes.app', 'https://mcp.e-actes.app']::text[]),
    CONSTRAINT oauth_grant_device_name CHECK (length(device_name) BETWEEN 1 AND 64),
    CONSTRAINT oauth_grant_revoked_reason CHECK (revoked_reason IN (
        'USER', 'ADMIN', 'SIGN_OUT', 'PASSWORD_CHANGED', 'REFRESH_TOKEN_REUSE', 'KEY_MISMATCH', 'CODE_REUSE',
        'ROLES_CHANGED'))
);
CREATE INDEX oauth_grant_user_idx ON oauth_grant (user_id) WHERE revoked_at IS NULL;

-- Authorization codes: single use, 60 seconds, bound to everything the user approved. Only the hash is stored.
CREATE TABLE oauth_authorization_code (
    code_hash       bytea       PRIMARY KEY,
    user_id         uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    client_id       text        NOT NULL,
    redirect_uri    text        NOT NULL,
    code_challenge  text        NOT NULL,       -- S256 only
    dpop_jkt        text        NOT NULL,
    resources       text[]      NOT NULL,
    scopes          text[]      NOT NULL,
    device_name     text        NOT NULL,
    expires_at      timestamptz NOT NULL,
    consumed_at     timestamptz,
    -- Set on exchange. A second exchange of the same code revokes this grant (RFC 6749 §4.1.2).
    grant_id        uuid        REFERENCES oauth_grant (id) ON DELETE CASCADE,
    created_at      timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT oauth_code_hash_length CHECK (octet_length(code_hash) = 32),
    CONSTRAINT oauth_code_redirect_loopback CHECK (redirect_uri ~ '^http://(127\.0\.0\.1|\[::1\]):[0-9]{1,5}/callback$'),
    CONSTRAINT oauth_code_challenge CHECK (code_challenge ~ '^[A-Za-z0-9_-]{43}$'),
    CONSTRAINT oauth_code_jkt CHECK (dpop_jkt ~ '^[A-Za-z0-9_-]{43}$')
);

-- Refresh tokens, rotated at every use. A token presented after it was rotated (used_at set) means someone
-- else holds a copy: the grant is revoked (reason REFRESH_TOKEN_REUSE). Idle lifetime 14 days.
CREATE TABLE oauth_refresh_token (
    token_hash   bytea       PRIMARY KEY,
    grant_id     uuid        NOT NULL REFERENCES oauth_grant (id) ON DELETE CASCADE,
    created_at   timestamptz NOT NULL DEFAULT now(),
    expires_at   timestamptz NOT NULL,           -- least(created_at + 14 days, grant.expires_at)
    used_at      timestamptz,

    CONSTRAINT oauth_refresh_hash_length CHECK (octet_length(token_hash) = 32)
);
CREATE INDEX oauth_refresh_grant_idx ON oauth_refresh_token (grant_id);

-- Retention (daily job, the API process):
--   app_user      unconfirmed and older than 7 days               -> DELETE (cascades)
--   user_token    expired or consumed for more than 7 days         -> DELETE
--   user_session  expired                                         -> DELETE
--   email_outbox  SENT for more than 30 days, FAILED for 90 days   -> DELETE (holds an email address)
--   oauth_authorization_code  expired or consumed for more than 1 day -> DELETE
--   oauth_refresh_token       expired or used for more than 1 day     -> DELETE
--   oauth_grant               expired or revoked for more than 30 days -> DELETE (the device list shows recent ones)
--
-- First admin (once, on the host, after that user registered and confirmed):
--   docker exec -it legi-db-1 psql -U legi legi \
--     -c "UPDATE eactes.app_user SET roles = ARRAY['USER','ADMIN'] WHERE email = 'you@example.fr'"
