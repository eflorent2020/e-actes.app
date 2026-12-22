-- The API's database role as in production (DEPLOY.md "Shared Postgres"): a plain role owning the `eactes` schema,
-- not a superuser. A superuser bypasses Row Level Security, so the backup tables' isolation is only tested this way.
CREATE ROLE eactes LOGIN PASSWORD 'eactes' NOSUPERUSER NOBYPASSRLS;
CREATE SCHEMA eactes AUTHORIZATION eactes;
ALTER ROLE eactes SET search_path = eactes;
