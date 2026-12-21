#!/usr/bin/env bash
# Smoke test of the two built images together (CI, before any push; also runnable locally):
#   scripts/ci_smoke.sh eactes-api:ci eactes-web:ci
# Reproduces the production database layout on a throwaway network: a Postgres with mcp's database `legi`
# (its own flyway_schema_history in public), the `eactes` role + schema created as deploy/install.sh does.
#   1. api: healthcheck healthy, /api/healthz/readiness UP, /api/ banner, Flyway ran in `eactes` only (V2),
#      JWKS public keys only, OAuth metadata, CSRF cookie, 401 without session, 403 without CSRF, Swagger UI
#   2. web: pre-rendered pages served, real 404 on an unknown path, /api/* forwarded to the api
set -euo pipefail

API_IMAGE=${1:?usage: ci_smoke.sh <api-image> <web-image>}
WEB_IMAGE=${2:?usage: ci_smoke.sh <api-image> <web-image>}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
PG_IMAGE=$(awk '/image: postgres:/ {print $2; exit}' "$ROOT/docker-compose.yml")
API_PORT=${SMOKE_API_PORT:-18095}
WEB_PORT=${SMOKE_WEB_PORT:-18085}
P=eactes-smoke-$$
PASS=$(openssl rand -hex 16)

cleanup() {
    for c in "$P-api" "$P-web" "$P-db"; do
        if docker inspect "$c" >/dev/null 2>&1; then
            [ "${SMOKE_FAILED:-0}" = 1 ] && { echo "--- logs of $c"; docker logs "$c" 2>&1 | tail -40 || true; }
            docker rm -f "$c" >/dev/null 2>&1 || true
        fi
    done
    docker network rm "$P" >/dev/null 2>&1 || true
}
trap cleanup EXIT
fail() { SMOKE_FAILED=1; echo "SMOKE FAILED: $*" >&2; exit 1; }
psql_admin() { docker exec -i "$P-db" psql -q -v ON_ERROR_STOP=1 -U legi -d legi "$@"; }

docker network create "$P" >/dev/null
docker run -d --name "$P-db" --network "$P" --network-alias db \
    -e POSTGRES_DB=legi -e POSTGRES_USER=legi -e POSTGRES_PASSWORD="$PASS" "$PG_IMAGE" >/dev/null
for _ in $(seq 60); do docker exec "$P-db" pg_isready -U legi -d legi >/dev/null 2>&1 && break; sleep 1; done
sleep 2  # the image restarts Postgres once after its init scripts

echo "== 0. production layout (mcp's objects + install.sh's role/schema)"
psql_admin <<SQL
CREATE TABLE public.flyway_schema_history (installed_rank int PRIMARY KEY, version varchar(50));
INSERT INTO public.flyway_schema_history VALUES (1, '1');
SELECT 'CREATE ROLE eactes LOGIN' WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'eactes')\gexec
ALTER ROLE eactes WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE CONNECTION LIMIT 10 PASSWORD '$PASS';
CREATE SCHEMA IF NOT EXISTS eactes AUTHORIZATION eactes;
ALTER ROLE eactes IN DATABASE legi SET search_path = eactes;
SQL

echo "== 1. api ($API_IMAGE)"
docker run -d --name "$P-api" --network "$P" --network-alias api -p "127.0.0.1:$API_PORT:8080" \
    -e EACTES_DB_URL="jdbc:postgresql://db:5432/legi?currentSchema=eactes" -e EACTES_DB_USER=eactes \
    -e EACTES_DB_PASSWORD="$PASS" -e EACTES_VERSION=smoke "$API_IMAGE" >/dev/null
ready=""
for _ in $(seq 60); do
    ready=$(curl -fsS "http://127.0.0.1:$API_PORT/api/healthz/readiness" 2>/dev/null || true)
    [ "$ready" = '{"status":"UP"}' ] && break
    sleep 2
done
[ "$ready" = '{"status":"UP"}' ] || fail "readiness: '$ready'"
grep -q '"service":"eactes-api"' <<< "$(curl -fsS "http://127.0.0.1:$API_PORT/api/")" || fail "banner"
[ "$(psql_admin -tAc 'select max(version::int) from eactes.flyway_schema_history where success')" -ge 2 ] \
    || fail "migration V2 (accounts) not applied"
jwks=$(curl -fsS "http://127.0.0.1:$API_PORT/api/.well-known/jwks.json") || fail "jwks"
echo "$jwks" | grep -q '"kty":"EC"' || fail "jwks has no EC key: $jwks"
if echo "$jwks" | grep -q '"d"'; then fail "jwks leaks a private key"; fi
grep -q '"dpop_signing_alg_values_supported"' <<< "$(curl -fsS "http://127.0.0.1:$API_PORT/api/.well-known/oauth-authorization-server")" \
    || fail "oauth metadata"
grep -qi '^set-cookie: XSRF-TOKEN=' <<< "$(curl -fsS -D - -o /dev/null "http://127.0.0.1:$API_PORT/api/auth/csrf")" || fail "csrf cookie"
code=$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$API_PORT/api/account")
[ "$code" = 401 ] || fail "GET /api/account without a session: $code (expected 401)"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' \
    "http://127.0.0.1:$API_PORT/api/auth/login")
[ "$code" = 403 ] || fail "POST /api/auth/login without CSRF: $code (expected 403)"
grep -q '^openapi: 3.1' <<< "$(curl -fsS "http://127.0.0.1:$API_PORT/api/openapi.yaml")" || fail "openapi.yaml"
curl -fsSL -o /dev/null "http://127.0.0.1:$API_PORT/api/swagger-ui.html" || fail "swagger ui"
[ "$(psql_admin -tAc 'select count(*) from eactes.flyway_schema_history where success')" -ge 1 ] \
    || fail "flyway did not run in schema eactes"
[ "$(psql_admin -tAc 'select count(*) from public.flyway_schema_history')" = 1 ] \
    || fail "mcp's public.flyway_schema_history was touched"
for _ in $(seq 30); do
    [ "$(docker inspect -f '{{.State.Health.Status}}' "$P-api")" = healthy ] && break
    sleep 2
done
[ "$(docker inspect -f '{{.State.Health.Status}}' "$P-api")" = healthy ] || fail "api container healthcheck"
echo "api: ready, healthy, Flyway V2 in schema eactes, public untouched, JWKS/metadata/CSRF/401/swagger ok"

echo "== 2. web ($WEB_IMAGE)"
docker run -d --name "$P-web" --network "$P" -p "127.0.0.1:$WEB_PORT:8080" -e API_UPSTREAM=api:8080 \
    "$WEB_IMAGE" >/dev/null
for _ in $(seq 30); do curl -fsS "http://127.0.0.1:$WEB_PORT/healthz" >/dev/null 2>&1 && break; sleep 1; done
grep -q '<h1' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/")" || fail "index.html not pre-rendered (no <h1>)"
code=$(curl -s -o "$ROOT/.smoke-404.html" -w '%{http_code}' "http://127.0.0.1:$WEB_PORT/some/deep/link")
[ "$code" = 404 ] || fail "/some/deep/link: $code (expected 404)"
grep -q '<h1' "$ROOT/.smoke-404.html" || fail "404 page not rendered"
rm -f "$ROOT/.smoke-404.html"
grep -q '"service":"eactes-api"' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/api/")" || fail "/api/ through web"
echo "web: pre-rendered pages, 404, /api forwarded"

echo "SMOKE OK: $API_IMAGE $WEB_IMAGE"
