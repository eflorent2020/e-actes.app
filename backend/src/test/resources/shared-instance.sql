-- The production layout (DEPLOY.md "Shared Postgres"), as deploy/install.sh prepares it on mcp's instance:
-- mcp's own objects in `public` (here: its Flyway history), the `eactes` role owning only the `eactes` schema.
CREATE TABLE public.flyway_schema_history (installed_rank int PRIMARY KEY, version varchar(50));
INSERT INTO public.flyway_schema_history VALUES (1, '1'), (2, '2'), (3, '3');
CREATE TABLE public.article (id text PRIMARY KEY);
CREATE ROLE eactes LOGIN PASSWORD 'eactes';
CREATE SCHEMA eactes AUTHORIZATION eactes;
ALTER ROLE eactes SET search_path = eactes;
