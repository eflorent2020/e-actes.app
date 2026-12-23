-- Encrypted backup and multi-device sync of the desktop app's vault (plugin repository: BACKUP-SPEC.md §4 and §6.1,
-- BACKUP-CRYPTO.md). Zero-knowledge: the server stores ciphertexts, hashes and public keys only.
--
-- Isolation: every table keyed by user_id has Row Level Security, FORCED (the API's role owns the tables, and an
-- owner would bypass plain RLS). The policy reads `eactes.user_id`, set by the API at the start of each backup
-- transaction from the verified access token (SELECT set_config('eactes.user_id', <sub>, true)), never from client
-- data. Without it, a query sees and writes nothing. Foreign-key cascades (account deletion) are not subject to RLS.

-- ---------------------------------------------------------------- accounts and OAuth

-- BACKUP_BETA: closed beta of the backup (the resource https://api.e-actes.app/backup is granted only to it).
ALTER TABLE app_user
    DROP CONSTRAINT app_user_roles_known,
    ADD CONSTRAINT app_user_roles_known
        CHECK (roles <@ ARRAY['USER', 'ADMIN', 'CUSTOMER', 'FREEBIE', 'BACKUP_BETA']::text[]),
    -- Backup volume granted to the account (0 = no backup), set by an admin or from the subscription.
    ADD COLUMN backup_quota_bytes bigint NOT NULL DEFAULT 0
        CONSTRAINT app_user_backup_quota CHECK (backup_quota_bytes >= 0);

ALTER TABLE oauth_grant
    DROP CONSTRAINT oauth_grant_resources,
    ADD CONSTRAINT oauth_grant_resources CHECK (cardinality(resources) > 0
        AND resources <@ ARRAY['https://ocr.e-actes.app', 'https://mcp.e-actes.app',
                               'https://api.e-actes.app/backup']::text[]);

-- ---------------------------------------------------------------- the mirror

-- The account's mirror of its vault: at most one per account.
CREATE TABLE backup_vault (
    user_id           uuid        PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    vault_id          uuid        NOT NULL,                  -- identity of the vault, new when the mirror is replaced
    storage_prefix    text        NOT NULL,                  -- random, unrelated to the account (S3 key prefix)
    label_ciphertext  bytea,                                 -- vault name, encrypted (display)
    epoch             bigint      NOT NULL DEFAULT 0,        -- current key epoch (BACKUP-CRYPTO.md §3)
    recovery_pub      bytea       NOT NULL,                  -- recovery public key (P-256, uncompressed)
    seq               bigint      NOT NULL DEFAULT 0,        -- last journal number
    head_n            bigint      NOT NULL DEFAULT 0,        -- last commit number
    head_token        bytea,                                 -- chain token of the last commit
    rotation_required boolean     NOT NULL DEFAULT false,    -- a device was revoked: epoch rotation pending
    format_version    smallint    NOT NULL DEFAULT 1,        -- highest format written in this mirror
    restored_at       timestamptz,                           -- a database restore moved this mirror back
    reencrypt_before  timestamptz,                           -- end of the progressive re-encryption
    created_at        timestamptz NOT NULL DEFAULT now(),
    replaced_at       timestamptz,
    display_label     text,                                  -- optional label IN CLEAR, typed by the user

    CONSTRAINT backup_vault_prefix_key UNIQUE (storage_prefix),
    CONSTRAINT backup_vault_prefix CHECK (storage_prefix ~ '^[0-9a-f]{32}$'),
    CONSTRAINT backup_vault_recovery_pub CHECK (octet_length(recovery_pub) = 65 AND get_byte(recovery_pub, 0) = 4),
    CONSTRAINT backup_vault_counters CHECK (epoch >= 0 AND seq >= 0 AND head_n >= 0),
    CONSTRAINT backup_vault_head CHECK ((head_n = 0) = (head_token IS NULL)),
    CONSTRAINT backup_vault_label CHECK (display_label IS NULL OR length(display_label) BETWEEN 1 AND 64)
);

-- Encrypted contents: one S3 object per uploaded version of a content (never shared between files).
CREATE TABLE backup_object (
    user_id         uuid        NOT NULL REFERENCES backup_vault (user_id) ON DELETE CASCADE,
    object_id       bytea       NOT NULL,                    -- 16 random bytes, drawn by the client
    epoch           bigint      NOT NULL,
    encrypted_size  bigint      NOT NULL,
    sha256          bytea       NOT NULL,                    -- SHA-256 of the ciphertext (checked on upload)
    status          text        NOT NULL DEFAULT 'PENDING',
    orphan_since    timestamptz,
    created_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, object_id),

    CONSTRAINT backup_object_id CHECK (octet_length(object_id) = 16),
    CONSTRAINT backup_object_sha256 CHECK (octet_length(sha256) = 32),
    CONSTRAINT backup_object_size CHECK (encrypted_size > 0),
    CONSTRAINT backup_object_status CHECK (status IN ('PENDING', 'AVAILABLE', 'ORPHAN', 'QUARANTINED', 'DELETED')),
    CONSTRAINT backup_object_orphan CHECK ((status IN ('ORPHAN', 'QUARANTINED')) = (orphan_since IS NOT NULL))
);
CREATE INDEX backup_object_orphan_idx ON backup_object (orphan_since) WHERE status = 'ORPHAN';

-- Current state of each file of the vault (no history; no entry for folders).
CREATE TABLE backup_file (
    user_id              uuid        NOT NULL REFERENCES backup_vault (user_id) ON DELETE CASCADE,
    file_id              uuid        NOT NULL,               -- drawn by the client, stable across renames
    revision             bigint      NOT NULL,
    seq                  bigint      NOT NULL,               -- position in the mirror's journal
    meta_ciphertext      bytea       NOT NULL,               -- path, size, date: encrypted
    object_id            bytea,                              -- content; NULL when deleted
    deleted              boolean     NOT NULL DEFAULT false,
    commit_n             bigint      NOT NULL,
    prev_meta_ciphertext bytea,                              -- previous state, kept during the grace period
    prev_object_id       bytea,                              --   to restore after a quarantine
    prev_until           timestamptz,
    updated_by           uuid        NOT NULL,               -- oauth_grant (device)
    updated_at           timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, file_id),

    CONSTRAINT backup_file_seq_key UNIQUE (user_id, seq),
    CONSTRAINT backup_file_object FOREIGN KEY (user_id, object_id) REFERENCES backup_object (user_id, object_id),
    CONSTRAINT backup_file_deleted CHECK (deleted = (object_id IS NULL)),
    CONSTRAINT backup_file_revision CHECK (revision >= 1 AND commit_n >= 1)
);

-- Usage of the account, kept in the same transactions as the objects. The quota is app_user.backup_quota_bytes.
CREATE TABLE backup_usage (
    user_id         uuid        PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    stored_bytes    bigint      NOT NULL DEFAULT 0,          -- AVAILABLE and ORPHAN objects (still in S3)
    reserved_bytes  bigint      NOT NULL DEFAULT 0,          -- announced uploads, not confirmed yet
    updated_at      timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT backup_usage_positive CHECK (stored_bytes >= 0 AND reserved_bytes >= 0)
);

-- ---------------------------------------------------------------- keys (BACKUP-CRYPTO.md §4 and §8)

-- Keyring of each epoch: authenticated header (recovery key, certified device keys), its tag, the recovery envelope.
CREATE TABLE backup_keyring (
    user_id         uuid        NOT NULL REFERENCES backup_vault (user_id) ON DELETE CASCADE,
    epoch           bigint      NOT NULL,
    header          bytea       NOT NULL,                    -- canonical header (enc("keyring", …))
    tag             bytea       NOT NULL,                    -- HMAC(K_cert_e, header)
    env_rec         bytea       NOT NULL,                    -- MK_e for the recovery key (ECIES)
    prev_key        bytea,                                   -- MK_{e-1} encrypted under epoch e
    created_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, epoch),

    CONSTRAINT backup_keyring_tag CHECK (octet_length(tag) = 32),
    CONSTRAINT backup_keyring_prev CHECK ((epoch = 0) = (prev_key IS NULL))
);

-- Public key and envelope of each device, per epoch.
CREATE TABLE backup_device_key (
    user_id         uuid        NOT NULL,
    epoch           bigint      NOT NULL,
    grant_id        uuid        NOT NULL REFERENCES oauth_grant (id) ON DELETE CASCADE,
    device_pub      bytea       NOT NULL,                    -- P-256, uncompressed (certified in the header)
    env_dev         bytea       NOT NULL,                    -- MK_e for this key (ECIES)
    PRIMARY KEY (user_id, epoch, grant_id),
    FOREIGN KEY (user_id, epoch) REFERENCES backup_keyring (user_id, epoch) ON DELETE CASCADE,

    CONSTRAINT backup_device_key_pub CHECK (octet_length(device_pub) = 65 AND get_byte(device_pub, 0) = 4)
);

-- Pairing requests of a new device (BACKUP-CRYPTO.md §8.2), 10 minutes.
CREATE TABLE backup_pairing (
    user_id         uuid        NOT NULL REFERENCES backup_vault (user_id) ON DELETE CASCADE,
    request_id      uuid        NOT NULL,
    grant_id        uuid        NOT NULL REFERENCES oauth_grant (id) ON DELETE CASCADE,
    device_pub      bytea       NOT NULL,
    tag             bytea,
    status          text        NOT NULL DEFAULT 'PENDING',
    expires_at      timestamptz NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, request_id),

    CONSTRAINT backup_pairing_status CHECK (status IN ('PENDING', 'ACCEPTED', 'CODE_SENT', 'APPROVED', 'REFUSED', 'EXPIRED')),
    CONSTRAINT backup_pairing_pub CHECK (octet_length(device_pub) = 65 AND get_byte(device_pub, 0) = 4),
    CONSTRAINT backup_pairing_tag CHECK (tag IS NULL OR octet_length(tag) = 32)
);

-- Chain of commits (hashes only, no content), kept 180 days.
CREATE TABLE backup_commit (
    user_id         uuid        NOT NULL REFERENCES backup_vault (user_id) ON DELETE CASCADE,
    n               bigint      NOT NULL,
    epoch           bigint      NOT NULL,
    prev_token      bytea,
    token           bytea       NOT NULL,                    -- HMAC(K_chain_e, body), computed by the client
    body            bytea       NOT NULL,                    -- canonical body (CommitBody)
    grant_id        uuid        NOT NULL,
    quarantined     boolean     NOT NULL DEFAULT false,
    created_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, n),

    CONSTRAINT backup_commit_token CHECK (octet_length(token) = 32),
    CONSTRAINT backup_commit_n CHECK (n >= 1)
);

-- ---------------------------------------------------------------- account page (BACKUP-SPEC.md §6.1)

-- S3 prefixes to erase entirely (account deleted, mirror replaced): no link to the account, which may be gone.
CREATE TABLE backup_purge (
    storage_prefix  text        PRIMARY KEY,
    requested_at    timestamptz NOT NULL DEFAULT now(),
    attempts        integer     NOT NULL DEFAULT 0,

    CONSTRAINT backup_purge_prefix CHECK (storage_prefix ~ '^[0-9a-f]{32}$')
);

-- Backup activity of each device.
CREATE TABLE backup_device (
    user_id         uuid        NOT NULL REFERENCES backup_vault (user_id) ON DELETE CASCADE,
    grant_id        uuid        NOT NULL REFERENCES oauth_grant (id) ON DELETE CASCADE,
    last_push_at    timestamptz,
    last_pull_at    timestamptz,
    last_pull_seq   bigint,
    disk_encryption text        NOT NULL DEFAULT 'UNKNOWN',
    os              text,
    client_version  text,
    status_at       timestamptz,
    wipe_requested  boolean     NOT NULL DEFAULT false,
    PRIMARY KEY (user_id, grant_id),

    CONSTRAINT backup_device_disk CHECK (disk_encryption IN ('ON', 'OFF', 'UNKNOWN')),
    CONSTRAINT backup_device_os CHECK (os IS NULL OR os IN ('windows', 'macos', 'linux'))
);

-- One point per day and account: used space, transferred volumes.
CREATE TABLE backup_usage_daily (
    user_id          uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    day              date        NOT NULL,
    stored_bytes     bigint      NOT NULL,
    uploaded_bytes   bigint      NOT NULL DEFAULT 0,
    downloaded_bytes bigint      NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, day)
);

-- Sensitive events shown on the account page (never a file name).
CREATE TABLE backup_event (
    id          bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    kind        text        NOT NULL,
    grant_id    uuid,
    detail      jsonb,                                       -- numbers only (files, bytes)
    created_at  timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT backup_event_kind CHECK (kind IN ('VAULT_CREATED', 'VAULT_REPLACED', 'VAULT_DELETED', 'MASS_DELETE',
        'QUARANTINE', 'DEVICE_REVOKED', 'ROTATION', 'WIPE_DONE', 'ROLLBACK_DETECTED', 'QUOTA_REACHED'))
);
CREATE INDEX backup_event_user_idx ON backup_event (user_id, created_at DESC);

-- ---------------------------------------------------------------- Row Level Security

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['backup_vault', 'backup_object', 'backup_file', 'backup_usage', 'backup_keyring',
                             'backup_device_key', 'backup_pairing', 'backup_commit', 'backup_device',
                             'backup_usage_daily', 'backup_event']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format($p$CREATE POLICY %I ON %I
            USING (user_id = NULLIF(current_setting('eactes.user_id', true), '')::uuid)
            WITH CHECK (user_id = NULLIF(current_setting('eactes.user_id', true), '')::uuid)$p$,
            t || '_owner', t);
    END LOOP;
END
$$;
