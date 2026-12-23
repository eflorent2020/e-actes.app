-- The backup on the account page and its alerts (plugin's BACKUP-SPEC.md §6.1).

-- Alerts already sent, so each is sent once per crossing (quota 80 % / 100 %) or per occurrence (late device).
CREATE TABLE backup_alert (
    user_id     uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    kind        text        NOT NULL,
    level       integer     NOT NULL DEFAULT 0,          -- quota: 0, 1 (80 %), 2 (100 %)
    subject     uuid,                                    -- late device: its grant
    sent_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT backup_alert_kind CHECK (kind IN ('QUOTA', 'DEVICE_LATE'))
);
CREATE UNIQUE INDEX backup_alert_once ON backup_alert (user_id, kind, coalesce(subject, '00000000-0000-0000-0000-000000000000'::uuid));
ALTER TABLE backup_alert ENABLE ROW LEVEL SECURITY;
ALTER TABLE backup_alert FORCE ROW LEVEL SECURITY;
CREATE POLICY backup_alert_owner ON backup_alert
    USING (user_id = NULLIF(current_setting('eactes.user_id', true), '')::uuid)
    WITH CHECK (user_id = NULLIF(current_setting('eactes.user_id', true), '')::uuid);

ALTER TABLE email_outbox
    DROP CONSTRAINT email_outbox_template,
    ADD CONSTRAINT email_outbox_template CHECK (template IN (
        'VERIFY_EMAIL', 'ALREADY_REGISTERED', 'RESET_PASSWORD', 'PASSWORD_CHANGED',
        'CONFIRM_DELETION', 'ACCOUNT_DELETED', 'DEVICE_REVOKED',
        'BACKUP_QUOTA_80', 'BACKUP_QUOTA_FULL', 'BACKUP_DEVICE_LATE', 'BACKUP_QUARANTINE', 'BACKUP_ROLLBACK',
        'BACKUP_VAULT_REPLACED', 'BACKUP_MASS_DELETE'));
