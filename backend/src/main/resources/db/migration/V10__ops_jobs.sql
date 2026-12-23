-- Heartbeats of the jobs run outside the API (the database backup, deploy/db-backup.sh): the API alerts the admins
-- when one is missing (plugin's BACKUP-SPEC.md §10.2). No account data.
CREATE TABLE ops_job (
    job         text        PRIMARY KEY,
    finished_at timestamptz NOT NULL,
    detail      jsonb
);

ALTER TABLE email_outbox
    DROP CONSTRAINT email_outbox_template,
    ADD CONSTRAINT email_outbox_template CHECK (template IN (
        'VERIFY_EMAIL', 'ALREADY_REGISTERED', 'RESET_PASSWORD', 'PASSWORD_CHANGED',
        'CONFIRM_DELETION', 'ACCOUNT_DELETED', 'DEVICE_REVOKED',
        'BACKUP_QUOTA_80', 'BACKUP_QUOTA_FULL', 'BACKUP_DEVICE_LATE', 'BACKUP_QUARANTINE', 'BACKUP_ROLLBACK',
        'BACKUP_VAULT_REPLACED', 'BACKUP_MASS_DELETE', 'OPS_DB_BACKUP_MISSING'));
