-- The account as a resource of the desktop app (https://api.e-actes.app/account): the plugin writes the account's
-- billing identity from its settings (DESIGN.md §4).
ALTER TABLE oauth_grant
    DROP CONSTRAINT oauth_grant_resources,
    ADD CONSTRAINT oauth_grant_resources CHECK (cardinality(resources) > 0
        AND resources <@ ARRAY['https://ocr.e-actes.app', 'https://mcp.e-actes.app',
                               'https://api.e-actes.app/backup', 'https://api.e-actes.app/account']::text[]);
