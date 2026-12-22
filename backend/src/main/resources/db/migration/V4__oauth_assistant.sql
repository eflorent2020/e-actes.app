-- MCP assistants (Claude Code, run by Claudian in Obsidian) as a second OAuth client, `eactes-assistant`, for mcp
-- only (DESIGN.md §1, « MCP assistants »). They cannot sign a DPoP proof per request: its grants and codes carry no key (dpop_jkt NULL), its tokens are
-- bearer tokens, and its callback is http://localhost:<port>/callback. The desktop app keeps every V2 rule:
-- a key on every grant and code, a 127.0.0.1 / [::1] callback.

ALTER TABLE oauth_grant
    ALTER COLUMN dpop_jkt DROP NOT NULL,
    DROP CONSTRAINT oauth_grant_client,
    DROP CONSTRAINT oauth_grant_jkt,
    ADD CONSTRAINT oauth_grant_client CHECK (client_id IN ('eactes-desktop', 'eactes-assistant')),
    ADD CONSTRAINT oauth_grant_jkt CHECK (dpop_jkt IS NULL OR dpop_jkt ~ '^[A-Za-z0-9_-]{43}$'),
    ADD CONSTRAINT oauth_grant_desktop_key CHECK (client_id <> 'eactes-desktop' OR dpop_jkt IS NOT NULL),
    ADD CONSTRAINT oauth_grant_assistant_mcp CHECK (client_id <> 'eactes-assistant'
        OR resources <@ ARRAY['https://mcp.e-actes.app']::text[]);

ALTER TABLE oauth_authorization_code
    ALTER COLUMN dpop_jkt DROP NOT NULL,
    DROP CONSTRAINT oauth_code_redirect_loopback,
    DROP CONSTRAINT oauth_code_jkt,
    ADD CONSTRAINT oauth_code_redirect_loopback CHECK (
        redirect_uri ~ '^http://(127\.0\.0\.1|\[::1\]):[0-9]{1,5}/callback$'
        OR (client_id = 'eactes-assistant' AND redirect_uri ~ '^http://localhost:[0-9]{1,5}/callback$')),
    ADD CONSTRAINT oauth_code_jkt CHECK (dpop_jkt IS NULL OR dpop_jkt ~ '^[A-Za-z0-9_-]{43}$'),
    ADD CONSTRAINT oauth_code_desktop_key CHECK (client_id <> 'eactes-desktop' OR dpop_jkt IS NOT NULL);
