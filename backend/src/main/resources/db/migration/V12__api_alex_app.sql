-- The API moves from https://api.e-actes.app to https://api.alex-app.fr: the backup and account resources follow
-- (application.yml eactes.oauth.resources). Existing grants and pending codes are rewritten in place so the
-- desktop app keeps its approval; the allowed list (V11) gets the new URIs. V5 and V11 are left as they ran.
ALTER TABLE oauth_grant DROP CONSTRAINT oauth_grant_resources;

UPDATE oauth_grant
SET resources = array_replace(array_replace(resources,
        'https://api.e-actes.app/backup', 'https://api.alex-app.fr/backup'),
        'https://api.e-actes.app/account', 'https://api.alex-app.fr/account')
WHERE resources && ARRAY['https://api.e-actes.app/backup', 'https://api.e-actes.app/account']::text[];

UPDATE oauth_authorization_code
SET resources = array_replace(array_replace(resources,
        'https://api.e-actes.app/backup', 'https://api.alex-app.fr/backup'),
        'https://api.e-actes.app/account', 'https://api.alex-app.fr/account')
WHERE resources && ARRAY['https://api.e-actes.app/backup', 'https://api.e-actes.app/account']::text[];

ALTER TABLE oauth_grant
    ADD CONSTRAINT oauth_grant_resources CHECK (cardinality(resources) > 0
        AND resources <@ ARRAY['https://ocr.e-actes.app', 'https://mcp.e-actes.app',
                               'https://api.alex-app.fr/backup', 'https://api.alex-app.fr/account']::text[]);
