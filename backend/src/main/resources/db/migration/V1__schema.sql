-- Schema of the API, in its final state (every former migration folded in). Unqualified names land in the
-- Flyway default schema (application.yml spring.flyway.default-schema), which is also the JDBC currentSchema.
-- Row Level Security: the backup tables are readable and writable only for the account whose id the API puts in
-- the setting alex.user_id at the start of each backup transaction (BackupRls).
-- Add V2__<what>.sql next to this file for any change; never edit an applied migration (Flyway checksums).

CREATE TABLE app_user (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    email text NOT NULL,
    password_hash text NOT NULL,
    roles text[] DEFAULT '{USER}'::text[] NOT NULL,
    locale text DEFAULT 'fr'::text NOT NULL,
    email_verified_at timestamp with time zone,
    terms_accepted_at timestamp with time zone NOT NULL,
    password_changed_at timestamp with time zone DEFAULT now() NOT NULL,
    last_login_at timestamp with time zone,
    failed_login_count integer DEFAULT 0 NOT NULL,
    locked_until timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    backup_quota_bytes bigint DEFAULT 0 NOT NULL,
    CONSTRAINT app_user_backup_quota CHECK ((backup_quota_bytes >= 0)),
    CONSTRAINT app_user_email_normalized CHECK (((email = lower(btrim(email))) AND ((length(email) >= 3) AND (length(email) <= 254)) AND (POSITION(('@'::text) IN (email)) > 1))),
    CONSTRAINT app_user_failed_login_count CHECK ((failed_login_count >= 0)),
    CONSTRAINT app_user_locale CHECK ((locale = ANY (ARRAY['fr'::text, 'en'::text]))),
    CONSTRAINT app_user_roles_has_user CHECK (('USER'::text = ANY (roles))),
    CONSTRAINT app_user_roles_known CHECK ((roles <@ ARRAY['USER'::text, 'ADMIN'::text, 'CUSTOMER'::text, 'FREEBIE'::text, 'BACKUP_BETA'::text]))
);

CREATE TABLE backup_alert (
    user_id uuid NOT NULL,
    kind text NOT NULL,
    level integer DEFAULT 0 NOT NULL,
    subject uuid,
    sent_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT backup_alert_kind CHECK ((kind = ANY (ARRAY['QUOTA'::text, 'DEVICE_LATE'::text])))
);

ALTER TABLE ONLY backup_alert FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_commit (
    user_id uuid NOT NULL,
    n bigint NOT NULL,
    epoch bigint NOT NULL,
    prev_token bytea,
    token bytea NOT NULL,
    body bytea NOT NULL,
    grant_id uuid NOT NULL,
    quarantined boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    last_seq bigint NOT NULL,
    entry_count integer NOT NULL,
    destroyed integer DEFAULT 0 NOT NULL,
    CONSTRAINT backup_commit_entries CHECK ((entry_count >= 0)),
    CONSTRAINT backup_commit_n CHECK ((n >= 1)),
    CONSTRAINT backup_commit_token CHECK ((octet_length(token) = 32))
);

ALTER TABLE ONLY backup_commit FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_confirmation (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    kind text NOT NULL,
    grant_id uuid NOT NULL,
    payload jsonb,
    status text DEFAULT 'PENDING'::text NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT backup_confirmation_kind CHECK ((kind = ANY (ARRAY['REPLACE'::text, 'DELETE'::text]))),
    CONSTRAINT backup_confirmation_status CHECK ((status = ANY (ARRAY['PENDING'::text, 'CONFIRMED'::text, 'CANCELLED'::text, 'EXPIRED'::text])))
);

ALTER TABLE ONLY backup_confirmation FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_device (
    user_id uuid NOT NULL,
    grant_id uuid NOT NULL,
    last_push_at timestamp with time zone,
    last_pull_at timestamp with time zone,
    last_pull_seq bigint,
    disk_encryption text DEFAULT 'UNKNOWN'::text NOT NULL,
    os text,
    client_version text,
    status_at timestamp with time zone,
    CONSTRAINT backup_device_disk CHECK ((disk_encryption = ANY (ARRAY['ON'::text, 'OFF'::text, 'UNKNOWN'::text]))),
    CONSTRAINT backup_device_os CHECK (((os IS NULL) OR (os = ANY (ARRAY['windows'::text, 'macos'::text, 'linux'::text]))))
);

ALTER TABLE ONLY backup_device FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_device_key (
    user_id uuid NOT NULL,
    epoch bigint NOT NULL,
    grant_id uuid NOT NULL,
    device_pub bytea NOT NULL,
    env_dev bytea NOT NULL,
    CONSTRAINT backup_device_key_pub CHECK (((octet_length(device_pub) = 65) AND (get_byte(device_pub, 0) = 4)))
);

ALTER TABLE ONLY backup_device_key FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_event (
    id bigint NOT NULL,
    user_id uuid NOT NULL,
    kind text NOT NULL,
    grant_id uuid,
    detail jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT backup_event_kind CHECK ((kind = ANY (ARRAY['VAULT_CREATED'::text, 'VAULT_REPLACED'::text, 'VAULT_DELETED'::text, 'MASS_DELETE'::text, 'QUARANTINE'::text, 'DEVICE_REVOKED'::text, 'ROTATION'::text, 'WIPE_DONE'::text, 'ROLLBACK_DETECTED'::text, 'QUOTA_REACHED'::text])))
);

ALTER TABLE ONLY backup_event FORCE ROW LEVEL SECURITY;

ALTER TABLE backup_event ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME backup_event_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE backup_file (
    user_id uuid NOT NULL,
    file_id uuid NOT NULL,
    revision bigint NOT NULL,
    seq bigint NOT NULL,
    meta_ciphertext bytea NOT NULL,
    object_id bytea,
    deleted boolean DEFAULT false NOT NULL,
    commit_n bigint NOT NULL,
    prev_meta_ciphertext bytea,
    prev_object_id bytea,
    prev_until timestamp with time zone,
    updated_by uuid NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    prev_revision bigint,
    prev_commit_n bigint,
    prev_epoch bigint,
    prev_deleted boolean,
    CONSTRAINT backup_file_deleted CHECK ((deleted = (object_id IS NULL))),
    CONSTRAINT backup_file_revision CHECK (((revision >= 1) AND (commit_n >= 1)))
);

ALTER TABLE ONLY backup_file FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_gc (
    user_id uuid NOT NULL,
    object_id bytea NOT NULL,
    due_at timestamp with time zone NOT NULL
);

CREATE TABLE backup_keyring (
    user_id uuid NOT NULL,
    epoch bigint NOT NULL,
    header bytea NOT NULL,
    tag bytea NOT NULL,
    env_rec bytea NOT NULL,
    prev_key bytea,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT backup_keyring_prev CHECK (((epoch = 0) = (prev_key IS NULL))),
    CONSTRAINT backup_keyring_tag CHECK ((octet_length(tag) = 32))
);

ALTER TABLE ONLY backup_keyring FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_object (
    user_id uuid NOT NULL,
    object_id bytea NOT NULL,
    epoch bigint NOT NULL,
    encrypted_size bigint NOT NULL,
    sha256 bytea NOT NULL,
    status text DEFAULT 'PENDING'::text NOT NULL,
    orphan_since timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT backup_object_id CHECK ((octet_length(object_id) = 16)),
    CONSTRAINT backup_object_orphan CHECK (((status = ANY (ARRAY['ORPHAN'::text, 'QUARANTINED'::text])) = (orphan_since IS NOT NULL))),
    CONSTRAINT backup_object_sha256 CHECK ((octet_length(sha256) = 32)),
    CONSTRAINT backup_object_size CHECK ((encrypted_size > 0)),
    CONSTRAINT backup_object_status CHECK ((status = ANY (ARRAY['PENDING'::text, 'AVAILABLE'::text, 'ORPHAN'::text, 'QUARANTINED'::text, 'DELETED'::text])))
);

ALTER TABLE ONLY backup_object FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_pairing (
    user_id uuid NOT NULL,
    request_id uuid NOT NULL,
    grant_id uuid NOT NULL,
    device_pub bytea NOT NULL,
    tag bytea,
    status text DEFAULT 'PENDING'::text NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT backup_pairing_pub CHECK (((octet_length(device_pub) = 65) AND (get_byte(device_pub, 0) = 4))),
    CONSTRAINT backup_pairing_status CHECK ((status = ANY (ARRAY['PENDING'::text, 'ACCEPTED'::text, 'CODE_SENT'::text, 'APPROVED'::text, 'REFUSED'::text, 'EXPIRED'::text]))),
    CONSTRAINT backup_pairing_tag CHECK (((tag IS NULL) OR (octet_length(tag) = 32)))
);

ALTER TABLE ONLY backup_pairing FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_purge (
    storage_prefix text NOT NULL,
    requested_at timestamp with time zone DEFAULT now() NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    CONSTRAINT backup_purge_prefix CHECK ((storage_prefix ~ '^[0-9a-f]{32}$'::text))
);

CREATE TABLE backup_usage (
    user_id uuid NOT NULL,
    stored_bytes bigint DEFAULT 0 NOT NULL,
    reserved_bytes bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT backup_usage_positive CHECK (((stored_bytes >= 0) AND (reserved_bytes >= 0)))
);

ALTER TABLE ONLY backup_usage FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_usage_daily (
    user_id uuid NOT NULL,
    day date NOT NULL,
    stored_bytes bigint NOT NULL,
    uploaded_bytes bigint DEFAULT 0 NOT NULL,
    downloaded_bytes bigint DEFAULT 0 NOT NULL
);

ALTER TABLE ONLY backup_usage_daily FORCE ROW LEVEL SECURITY;

CREATE TABLE backup_vault (
    user_id uuid NOT NULL,
    vault_id uuid NOT NULL,
    storage_prefix text NOT NULL,
    label_ciphertext bytea,
    epoch bigint DEFAULT 0 NOT NULL,
    recovery_pub bytea NOT NULL,
    seq bigint DEFAULT 0 NOT NULL,
    head_n bigint DEFAULT 0 NOT NULL,
    head_token bytea,
    rotation_required boolean DEFAULT false NOT NULL,
    format_version smallint DEFAULT 1 NOT NULL,
    restored_at timestamp with time zone,
    reencrypt_before timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    replaced_at timestamp with time zone,
    display_label text,
    quarantine_n bigint,
    quarantine_decision text,
    CONSTRAINT backup_vault_counters CHECK (((epoch >= 0) AND (seq >= 0) AND (head_n >= 0))),
    CONSTRAINT backup_vault_head CHECK (((head_n = 0) = (head_token IS NULL))),
    CONSTRAINT backup_vault_label CHECK (((display_label IS NULL) OR ((length(display_label) >= 1) AND (length(display_label) <= 64)))),
    CONSTRAINT backup_vault_prefix CHECK ((storage_prefix ~ '^[0-9a-f]{32}$'::text)),
    CONSTRAINT backup_vault_quarantine CHECK (((quarantine_decision IS NULL) OR (quarantine_decision = ANY (ARRAY['PENDING'::text, 'RESTORE'::text])))),
    CONSTRAINT backup_vault_recovery_pub CHECK (((octet_length(recovery_pub) = 65) AND (get_byte(recovery_pub, 0) = 4)))
);

ALTER TABLE ONLY backup_vault FORCE ROW LEVEL SECURITY;

CREATE TABLE billing_profile (
    user_id uuid NOT NULL,
    company text NOT NULL,
    address text NOT NULL,
    siren text NOT NULL,
    siret text,
    vat_number text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT billing_profile_address CHECK (((length(btrim(address)) >= 1) AND (length(btrim(address)) <= 500))),
    CONSTRAINT billing_profile_company CHECK (((length(btrim(company)) >= 1) AND (length(btrim(company)) <= 160))),
    CONSTRAINT billing_profile_siren CHECK ((siren ~ '^[0-9]{9}$'::text)),
    CONSTRAINT billing_profile_siret CHECK (((siret IS NULL) OR (siret ~ '^[0-9]{14}$'::text))),
    CONSTRAINT billing_profile_siret_of_siren CHECK (((siret IS NULL) OR ("left"(siret, 9) = siren))),
    CONSTRAINT billing_profile_updated_at CHECK ((updated_at >= created_at)),
    CONSTRAINT billing_profile_vat_number CHECK (((vat_number IS NULL) OR (vat_number ~ '^FR[0-9]{2}[0-9A-Z]{9}$'::text)))
);

CREATE TABLE email_outbox (
    id bigint NOT NULL,
    user_id uuid,
    recipient text NOT NULL,
    template text NOT NULL,
    locale text DEFAULT 'fr'::text NOT NULL,
    params jsonb DEFAULT '{}'::jsonb NOT NULL,
    status text DEFAULT 'PENDING'::text NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone DEFAULT now() NOT NULL,
    resend_id text,
    last_error text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    sent_at timestamp with time zone,
    CONSTRAINT email_outbox_locale CHECK ((locale = ANY (ARRAY['fr'::text, 'en'::text]))),
    CONSTRAINT email_outbox_status CHECK ((status = ANY (ARRAY['PENDING'::text, 'SENT'::text, 'FAILED'::text]))),
    CONSTRAINT email_outbox_template CHECK ((template = ANY (ARRAY['VERIFY_EMAIL'::text, 'ALREADY_REGISTERED'::text, 'RESET_PASSWORD'::text, 'PASSWORD_CHANGED'::text, 'CONFIRM_DELETION'::text, 'ACCOUNT_DELETED'::text, 'DEVICE_REVOKED'::text, 'BACKUP_QUOTA_80'::text, 'BACKUP_QUOTA_FULL'::text, 'BACKUP_DEVICE_LATE'::text, 'BACKUP_QUARANTINE'::text, 'BACKUP_ROLLBACK'::text, 'BACKUP_VAULT_REPLACED'::text, 'BACKUP_MASS_DELETE'::text, 'OPS_DB_BACKUP_MISSING'::text])))
);

ALTER TABLE email_outbox ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME email_outbox_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE oauth_authorization_code (
    code_hash bytea NOT NULL,
    user_id uuid NOT NULL,
    client_id text NOT NULL,
    redirect_uri text NOT NULL,
    code_challenge text NOT NULL,
    dpop_jkt text,
    resources text[] NOT NULL,
    scopes text[] NOT NULL,
    device_name text NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    consumed_at timestamp with time zone,
    grant_id uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT oauth_code_challenge CHECK ((code_challenge ~ '^[A-Za-z0-9_-]{43}$'::text)),
    CONSTRAINT oauth_code_desktop_key CHECK (((client_id <> 'eactes-desktop'::text) OR (dpop_jkt IS NOT NULL))),
    CONSTRAINT oauth_code_hash_length CHECK ((octet_length(code_hash) = 32)),
    CONSTRAINT oauth_code_jkt CHECK (((dpop_jkt IS NULL) OR (dpop_jkt ~ '^[A-Za-z0-9_-]{43}$'::text))),
    CONSTRAINT oauth_code_redirect_loopback CHECK (((redirect_uri ~ '^http://(127\.0\.0\.1|\[::1\]):[0-9]{1,5}/callback$'::text) OR ((client_id = 'eactes-assistant'::text) AND (redirect_uri ~ '^http://localhost:[0-9]{1,5}/callback$'::text))))
);

CREATE TABLE oauth_grant (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    user_id uuid NOT NULL,
    client_id text NOT NULL,
    device_name text NOT NULL,
    dpop_jkt text,
    resources text[] NOT NULL,
    scopes text[] NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    last_used_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    revoked_at timestamp with time zone,
    revoked_reason text,
    wipe_requested boolean DEFAULT false NOT NULL,
    CONSTRAINT oauth_grant_assistant_mcp CHECK (((client_id <> 'eactes-assistant'::text) OR (resources <@ ARRAY['https://mcp.alex-app.fr'::text]))),
    CONSTRAINT oauth_grant_client CHECK ((client_id = ANY (ARRAY['eactes-desktop'::text, 'eactes-assistant'::text]))),
    CONSTRAINT oauth_grant_desktop_key CHECK (((client_id <> 'eactes-desktop'::text) OR (dpop_jkt IS NOT NULL))),
    CONSTRAINT oauth_grant_device_name CHECK (((length(device_name) >= 1) AND (length(device_name) <= 64))),
    CONSTRAINT oauth_grant_jkt CHECK (((dpop_jkt IS NULL) OR (dpop_jkt ~ '^[A-Za-z0-9_-]{43}$'::text))),
    CONSTRAINT oauth_grant_resources CHECK (((cardinality(resources) > 0) AND (resources <@ ARRAY['https://ocr.alex-app.fr'::text, 'https://mcp.alex-app.fr'::text, 'https://api.alex-app.fr/backup'::text, 'https://api.alex-app.fr/account'::text]))),
    CONSTRAINT oauth_grant_revoked_reason CHECK ((revoked_reason = ANY (ARRAY['USER'::text, 'ADMIN'::text, 'SIGN_OUT'::text, 'PASSWORD_CHANGED'::text, 'REFRESH_TOKEN_REUSE'::text, 'KEY_MISMATCH'::text, 'CODE_REUSE'::text, 'ROLES_CHANGED'::text])))
);

CREATE TABLE oauth_refresh_token (
    token_hash bytea NOT NULL,
    grant_id uuid NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    used_at timestamp with time zone,
    CONSTRAINT oauth_refresh_hash_length CHECK ((octet_length(token_hash) = 32))
);

CREATE TABLE ops_job (
    job text NOT NULL,
    finished_at timestamp with time zone NOT NULL,
    detail jsonb
);

CREATE TABLE user_session (
    id bigint NOT NULL,
    user_id uuid NOT NULL,
    token_hash bytea NOT NULL,
    user_agent text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    last_seen_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    CONSTRAINT user_session_hash_length CHECK ((octet_length(token_hash) = 32))
);

ALTER TABLE user_session ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME user_session_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE user_token (
    id bigint NOT NULL,
    user_id uuid NOT NULL,
    purpose text NOT NULL,
    token_hash bytea NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    consumed_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT user_token_hash_length CHECK ((octet_length(token_hash) = 32)),
    CONSTRAINT user_token_purpose CHECK ((purpose = ANY (ARRAY['VERIFY_EMAIL'::text, 'RESET_PASSWORD'::text, 'DELETE_ACCOUNT'::text])))
);

ALTER TABLE user_token ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME user_token_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

ALTER TABLE ONLY app_user
    ADD CONSTRAINT app_user_email_key UNIQUE (email);

ALTER TABLE ONLY app_user
    ADD CONSTRAINT app_user_pkey PRIMARY KEY (id);

ALTER TABLE ONLY backup_commit
    ADD CONSTRAINT backup_commit_pkey PRIMARY KEY (user_id, n);

ALTER TABLE ONLY backup_confirmation
    ADD CONSTRAINT backup_confirmation_pkey PRIMARY KEY (id);

ALTER TABLE ONLY backup_device_key
    ADD CONSTRAINT backup_device_key_pkey PRIMARY KEY (user_id, epoch, grant_id);

ALTER TABLE ONLY backup_device
    ADD CONSTRAINT backup_device_pkey PRIMARY KEY (user_id, grant_id);

ALTER TABLE ONLY backup_event
    ADD CONSTRAINT backup_event_pkey PRIMARY KEY (id);

ALTER TABLE ONLY backup_file
    ADD CONSTRAINT backup_file_pkey PRIMARY KEY (user_id, file_id);

ALTER TABLE ONLY backup_file
    ADD CONSTRAINT backup_file_seq_key UNIQUE (user_id, seq);

ALTER TABLE ONLY backup_gc
    ADD CONSTRAINT backup_gc_pkey PRIMARY KEY (user_id, object_id);

ALTER TABLE ONLY backup_keyring
    ADD CONSTRAINT backup_keyring_pkey PRIMARY KEY (user_id, epoch);

ALTER TABLE ONLY backup_object
    ADD CONSTRAINT backup_object_pkey PRIMARY KEY (user_id, object_id);

ALTER TABLE ONLY backup_pairing
    ADD CONSTRAINT backup_pairing_pkey PRIMARY KEY (user_id, request_id);

ALTER TABLE ONLY backup_purge
    ADD CONSTRAINT backup_purge_pkey PRIMARY KEY (storage_prefix);

ALTER TABLE ONLY backup_usage_daily
    ADD CONSTRAINT backup_usage_daily_pkey PRIMARY KEY (user_id, day);

ALTER TABLE ONLY backup_usage
    ADD CONSTRAINT backup_usage_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY backup_vault
    ADD CONSTRAINT backup_vault_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY backup_vault
    ADD CONSTRAINT backup_vault_prefix_key UNIQUE (storage_prefix);

ALTER TABLE ONLY billing_profile
    ADD CONSTRAINT billing_profile_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY email_outbox
    ADD CONSTRAINT email_outbox_pkey PRIMARY KEY (id);

ALTER TABLE ONLY oauth_authorization_code
    ADD CONSTRAINT oauth_authorization_code_pkey PRIMARY KEY (code_hash);

ALTER TABLE ONLY oauth_grant
    ADD CONSTRAINT oauth_grant_pkey PRIMARY KEY (id);

ALTER TABLE ONLY oauth_refresh_token
    ADD CONSTRAINT oauth_refresh_token_pkey PRIMARY KEY (token_hash);

ALTER TABLE ONLY ops_job
    ADD CONSTRAINT ops_job_pkey PRIMARY KEY (job);

ALTER TABLE ONLY user_session
    ADD CONSTRAINT user_session_hash_key UNIQUE (token_hash);

ALTER TABLE ONLY user_session
    ADD CONSTRAINT user_session_pkey PRIMARY KEY (id);

ALTER TABLE ONLY user_token
    ADD CONSTRAINT user_token_hash_key UNIQUE (token_hash);

ALTER TABLE ONLY user_token
    ADD CONSTRAINT user_token_pkey PRIMARY KEY (id);

CREATE INDEX app_user_roles_idx ON app_user USING gin (roles);

CREATE INDEX app_user_unverified_idx ON app_user USING btree (created_at) WHERE (email_verified_at IS NULL);

CREATE UNIQUE INDEX backup_alert_once ON backup_alert USING btree (user_id, kind, COALESCE(subject, '00000000-0000-0000-0000-000000000000'::uuid));

CREATE INDEX backup_commit_last_seq_idx ON backup_commit USING btree (user_id, last_seq);

CREATE INDEX backup_event_user_idx ON backup_event USING btree (user_id, created_at DESC);

CREATE INDEX backup_gc_due_idx ON backup_gc USING btree (due_at);

CREATE INDEX backup_object_orphan_idx ON backup_object USING btree (orphan_since) WHERE (status = 'ORPHAN'::text);

CREATE INDEX backup_object_pending_idx ON backup_object USING btree (user_id, created_at) WHERE (status = 'PENDING'::text);

CREATE INDEX email_outbox_due_idx ON email_outbox USING btree (next_attempt_at) WHERE (status = 'PENDING'::text);

CREATE INDEX oauth_grant_user_idx ON oauth_grant USING btree (user_id) WHERE (revoked_at IS NULL);

CREATE INDEX oauth_refresh_grant_idx ON oauth_refresh_token USING btree (grant_id);

CREATE INDEX user_session_expires_idx ON user_session USING btree (expires_at);

CREATE INDEX user_session_user_idx ON user_session USING btree (user_id);

CREATE INDEX user_token_live_idx ON user_token USING btree (user_id, purpose) WHERE (consumed_at IS NULL);

ALTER TABLE ONLY backup_alert
    ADD CONSTRAINT backup_alert_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_commit
    ADD CONSTRAINT backup_commit_user_id_fkey FOREIGN KEY (user_id) REFERENCES backup_vault(user_id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_confirmation
    ADD CONSTRAINT backup_confirmation_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_device
    ADD CONSTRAINT backup_device_grant_id_fkey FOREIGN KEY (grant_id) REFERENCES oauth_grant(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_device_key
    ADD CONSTRAINT backup_device_key_grant_id_fkey FOREIGN KEY (grant_id) REFERENCES oauth_grant(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_device_key
    ADD CONSTRAINT backup_device_key_user_id_epoch_fkey FOREIGN KEY (user_id, epoch) REFERENCES backup_keyring(user_id, epoch) ON DELETE CASCADE;

ALTER TABLE ONLY backup_device
    ADD CONSTRAINT backup_device_user_id_fkey FOREIGN KEY (user_id) REFERENCES backup_vault(user_id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_event
    ADD CONSTRAINT backup_event_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_file
    ADD CONSTRAINT backup_file_object FOREIGN KEY (user_id, object_id) REFERENCES backup_object(user_id, object_id);

ALTER TABLE ONLY backup_file
    ADD CONSTRAINT backup_file_user_id_fkey FOREIGN KEY (user_id) REFERENCES backup_vault(user_id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_gc
    ADD CONSTRAINT backup_gc_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_keyring
    ADD CONSTRAINT backup_keyring_user_id_fkey FOREIGN KEY (user_id) REFERENCES backup_vault(user_id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_object
    ADD CONSTRAINT backup_object_user_id_fkey FOREIGN KEY (user_id) REFERENCES backup_vault(user_id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_pairing
    ADD CONSTRAINT backup_pairing_grant_id_fkey FOREIGN KEY (grant_id) REFERENCES oauth_grant(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_pairing
    ADD CONSTRAINT backup_pairing_user_id_fkey FOREIGN KEY (user_id) REFERENCES backup_vault(user_id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_usage_daily
    ADD CONSTRAINT backup_usage_daily_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_usage
    ADD CONSTRAINT backup_usage_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY backup_vault
    ADD CONSTRAINT backup_vault_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY billing_profile
    ADD CONSTRAINT billing_profile_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY email_outbox
    ADD CONSTRAINT email_outbox_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE SET NULL;

ALTER TABLE ONLY oauth_authorization_code
    ADD CONSTRAINT oauth_authorization_code_grant_id_fkey FOREIGN KEY (grant_id) REFERENCES oauth_grant(id) ON DELETE CASCADE;

ALTER TABLE ONLY oauth_authorization_code
    ADD CONSTRAINT oauth_authorization_code_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY oauth_grant
    ADD CONSTRAINT oauth_grant_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY oauth_refresh_token
    ADD CONSTRAINT oauth_refresh_token_grant_id_fkey FOREIGN KEY (grant_id) REFERENCES oauth_grant(id) ON DELETE CASCADE;

ALTER TABLE ONLY user_session
    ADD CONSTRAINT user_session_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE ONLY user_token
    ADD CONSTRAINT user_token_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE;

ALTER TABLE backup_alert ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_alert_owner ON backup_alert USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_commit ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_commit_owner ON backup_commit USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_confirmation ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_confirmation_owner ON backup_confirmation USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_device ENABLE ROW LEVEL SECURITY;

ALTER TABLE backup_device_key ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_device_key_owner ON backup_device_key USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

CREATE POLICY backup_device_owner ON backup_device USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_event ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_event_owner ON backup_event USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_file ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_file_owner ON backup_file USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_keyring ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_keyring_owner ON backup_keyring USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_object ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_object_owner ON backup_object USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_pairing ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_pairing_owner ON backup_pairing USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_usage ENABLE ROW LEVEL SECURITY;

ALTER TABLE backup_usage_daily ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_usage_daily_owner ON backup_usage_daily USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

CREATE POLICY backup_usage_owner ON backup_usage USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));

ALTER TABLE backup_vault ENABLE ROW LEVEL SECURITY;

CREATE POLICY backup_vault_owner ON backup_vault USING ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid)) WITH CHECK ((user_id = (NULLIF(current_setting('alex.user_id'::text, true), ''::text))::uuid));
