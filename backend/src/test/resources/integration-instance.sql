-- The API's database role as in production (DEPLOY.md "Shared Postgres"): a plain role owning the `alex` schema,
-- not a superuser. A superuser bypasses Row Level Security, so the backup tables' isolation is only tested this way.
CREATE ROLE alex LOGIN PASSWORD 'alex' NOSUPERUSER NOBYPASSRLS;
CREATE SCHEMA alex AUTHORIZATION alex;
ALTER ROLE alex SET search_path = alex;
