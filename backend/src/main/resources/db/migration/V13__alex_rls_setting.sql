-- Row Level Security of the backup tables: the owner is read from the setting alex.user_id, set by the API at the
-- start of each backup transaction from the verified access token (BackupRls). Same policies as V5, V7 and V9,
-- on the new setting name.
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['backup_vault', 'backup_object', 'backup_file', 'backup_usage', 'backup_keyring',
                             'backup_device_key', 'backup_pairing', 'backup_commit', 'backup_device',
                             'backup_usage_daily', 'backup_event', 'backup_confirmation', 'backup_alert']
    LOOP
        EXECUTE format($p$ALTER POLICY %I ON %I
            USING (user_id = NULLIF(current_setting('alex.user_id', true), '')::uuid)
            WITH CHECK (user_id = NULLIF(current_setting('alex.user_id', true), '')::uuid)$p$,
            t || '_owner', t);
    END LOOP;
END
$$;
