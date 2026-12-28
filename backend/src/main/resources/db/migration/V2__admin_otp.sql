-- Second factor of the administrators (CONCEPTION-admin-otp.md §A7): TOTP secret (encrypted), recovery codes
-- (hashed like passwords), verification state carried by the server session. And the admin audit trail, shared by
-- every later admin feature (model router, billing).

CREATE TABLE user_otp (
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    status text NOT NULL CHECK (status IN ('PENDING', 'ACTIVE')),
    secret_ciphertext bytea NOT NULL,
    secret_kid text NOT NULL,
    pending_secret_ciphertext bytea,
    pending_secret_kid text,
    pending_expires_at timestamptz,
    last_used_step bigint NOT NULL DEFAULT 0,
    failed_count integer NOT NULL DEFAULT 0 CHECK (failed_count >= 0),
    failed_window_start timestamptz,
    locked_until timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    activated_at timestamptz,
    last_used_at timestamptz,
    CHECK ((pending_secret_ciphertext IS NULL) = (pending_expires_at IS NULL)),
    CHECK ((pending_secret_ciphertext IS NULL) = (pending_secret_kid IS NULL)),
    CHECK ((status = 'ACTIVE') = (activated_at IS NOT NULL))
);

CREATE TABLE user_otp_recovery_code (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    code_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    used_at timestamptz
);
CREATE INDEX user_otp_recovery_code_live ON user_otp_recovery_code (user_id) WHERE used_at IS NULL;

ALTER TABLE user_session ADD COLUMN mfa_verified_at timestamptz;
ALTER TABLE user_session ADD COLUMN mfa_step_up_at timestamptz;

CREATE TABLE admin_event (
    id bigserial PRIMARY KEY,
    admin_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    target text NOT NULL,
    action text NOT NULL,
    detail jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX admin_event_created ON admin_event (created_at DESC);

ALTER TABLE email_outbox DROP CONSTRAINT email_outbox_template;
ALTER TABLE email_outbox ADD CONSTRAINT email_outbox_template CHECK (template = ANY (ARRAY[
    'VERIFY_EMAIL', 'ALREADY_REGISTERED', 'RESET_PASSWORD', 'PASSWORD_CHANGED', 'CONFIRM_DELETION', 'ACCOUNT_DELETED',
    'DEVICE_REVOKED', 'BACKUP_QUOTA_80', 'BACKUP_QUOTA_FULL', 'BACKUP_DEVICE_LATE', 'BACKUP_QUARANTINE',
    'BACKUP_ROLLBACK', 'BACKUP_VAULT_REPLACED', 'BACKUP_MASS_DELETE', 'OPS_DB_BACKUP_MISSING',
    'ADMIN_OTP_ENABLED', 'ADMIN_OTP_RESET', 'ADMIN_OTP_RECOVERY_USED', 'ADMIN_OTP_FAILURES',
    'ADMIN_SENSITIVE_ACTION']::text[]));
