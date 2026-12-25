-- The services move to alex-app.fr: the API from https://api.e-actes.app to https://api.alex-app.fr (its backup and
-- account resources follow), OCR to https://ocr.alex-app.fr and MCP to https://mcp.alex-app.fr (application.yml
-- eactes.oauth.resources). Existing grants and pending codes are rewritten in place so the desktop app and the
-- assistants keep their approval; the allowed lists (V11, V4) get the new URIs. V2, V4, V5 and V11 are left as
-- they ran (Flyway checksums).
ALTER TABLE oauth_grant
    DROP CONSTRAINT oauth_grant_resources,
    DROP CONSTRAINT oauth_grant_assistant_mcp;

UPDATE oauth_grant SET resources = array_replace(array_replace(array_replace(array_replace(resources,
        'https://api.e-actes.app/backup', 'https://api.alex-app.fr/backup'),
        'https://api.e-actes.app/account', 'https://api.alex-app.fr/account'),
        'https://ocr.e-actes.app', 'https://ocr.alex-app.fr'),
        'https://mcp.e-actes.app', 'https://mcp.alex-app.fr')
WHERE resources && ARRAY['https://api.e-actes.app/backup', 'https://api.e-actes.app/account', 'https://ocr.e-actes.app', 'https://mcp.e-actes.app']::text[];

UPDATE oauth_authorization_code SET resources = array_replace(array_replace(array_replace(array_replace(resources,
        'https://api.e-actes.app/backup', 'https://api.alex-app.fr/backup'),
        'https://api.e-actes.app/account', 'https://api.alex-app.fr/account'),
        'https://ocr.e-actes.app', 'https://ocr.alex-app.fr'),
        'https://mcp.e-actes.app', 'https://mcp.alex-app.fr')
WHERE resources && ARRAY['https://api.e-actes.app/backup', 'https://api.e-actes.app/account', 'https://ocr.e-actes.app', 'https://mcp.e-actes.app']::text[];

ALTER TABLE oauth_grant
    ADD CONSTRAINT oauth_grant_resources CHECK (cardinality(resources) > 0
        AND resources <@ ARRAY['https://ocr.alex-app.fr', 'https://mcp.alex-app.fr',
                               'https://api.alex-app.fr/backup', 'https://api.alex-app.fr/account']::text[]),
    ADD CONSTRAINT oauth_grant_assistant_mcp CHECK (client_id <> 'eactes-assistant'
        OR resources <@ ARRAY['https://mcp.alex-app.fr']::text[]);
