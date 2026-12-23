-- Revocation of a backup device (plugin's BACKUP-SPEC.md §7.7): the confirmation email, and the remote wipe asked at
-- revocation, kept on the grant itself (read by the backup filter before any account is bound).

ALTER TABLE oauth_grant ADD COLUMN wipe_requested boolean NOT NULL DEFAULT false;

ALTER TABLE email_outbox
    DROP CONSTRAINT email_outbox_template,
    ADD CONSTRAINT email_outbox_template CHECK (template IN (
        'VERIFY_EMAIL', 'ALREADY_REGISTERED', 'RESET_PASSWORD', 'PASSWORD_CHANGED',
        'CONFIRM_DELETION', 'ACCOUNT_DELETED', 'DEVICE_REVOKED'));

-- The wipe flag moved to oauth_grant.
ALTER TABLE backup_device DROP COLUMN wipe_requested;
