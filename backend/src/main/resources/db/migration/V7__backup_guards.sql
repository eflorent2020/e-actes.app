-- Safeguards of the backup (plugin's BACKUP-SPEC.md §7.6 and §10): quarantine of mass destructions, erasing queue,
-- confirmations on the site for destructive operations.

-- Entries a commit deleted or whose content it replaced (quarantine counts them over an hour).
ALTER TABLE backup_commit ADD COLUMN destroyed integer NOT NULL DEFAULT 0;

-- A quarantine waiting for the lawyer (confirm on the site, or restore the previous state).
ALTER TABLE backup_vault
    ADD COLUMN quarantine_n bigint,
    ADD COLUMN quarantine_decision text,
    ADD CONSTRAINT backup_vault_quarantine CHECK (quarantine_decision IS NULL OR quarantine_decision IN ('PENDING', 'RESTORE'));

-- Erasing queue: objects no file uses any more, erased after the grace period by the erasing task, which runs across
-- accounts. Identifiers only (no RLS): the task binds each row's account before touching its data.
CREATE TABLE backup_gc (
    user_id    uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    object_id  bytea       NOT NULL,
    due_at     timestamptz NOT NULL,
    PRIMARY KEY (user_id, object_id)
);
CREATE INDEX backup_gc_due_idx ON backup_gc (due_at);

-- Destructive operations asked by a device (replace or delete the mirror): executed only once confirmed on the site.
CREATE TABLE backup_confirmation (
    id          uuid        PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    kind        text        NOT NULL,
    grant_id    uuid        NOT NULL,
    payload     jsonb,                                       -- the new mirror (replace): ids, public keys, envelopes
    status      text        NOT NULL DEFAULT 'PENDING',
    expires_at  timestamptz NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT backup_confirmation_kind CHECK (kind IN ('REPLACE', 'DELETE')),
    CONSTRAINT backup_confirmation_status CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED'))
);
ALTER TABLE backup_confirmation ENABLE ROW LEVEL SECURITY;
ALTER TABLE backup_confirmation FORCE ROW LEVEL SECURITY;
CREATE POLICY backup_confirmation_owner ON backup_confirmation
    USING (user_id = NULLIF(current_setting('eactes.user_id', true), '')::uuid)
    WITH CHECK (user_id = NULLIF(current_setting('eactes.user_id', true), '')::uuid);

-- What a device needs to restore the previous state of an entry after a quarantine: the AAD of its previous metadata.
ALTER TABLE backup_file
    ADD COLUMN prev_revision bigint,
    ADD COLUMN prev_commit_n bigint,
    ADD COLUMN prev_epoch bigint,
    ADD COLUMN prev_deleted boolean;
