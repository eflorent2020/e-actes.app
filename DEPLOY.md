# Deployment (poney.pianoml.org)

The stack runs in `/opt/eactes` (Compose project `eactes`) behind the host's shared edge Caddy, the same way as
mcp.e-actes.app (`/opt/legi`), the OCR API (`/opt/ocr`) and PianoML.

- **The edge is not ours.** `/opt/pianoml/edge/caddy/Caddyfile` (Ansible-managed by PianoML) ends with
  `import sites/*.caddy`. We only add `sites/www.caddy` (from `deploy/caddy/www.caddy`), then
  **`caddy validate` before `caddy reload`**: a broken site file blocks reloads for every site on the host.
- **No published ports** in production (`docker-compose.prod.yml`): published ports bypass the host
  firewall. `api` and `web` join the `pianoml-edge` network as `eactes-api` / `eactes-web`.
- **Two hosts:** `api.e-actes.app/<path>` → `eactes-api:8080/api/<path>` (the public API host);
  `www.e-actes.app/api/*` → `eactes-api:8080` (same-origin for the site), everything else → `eactes-web:8080`.
- **No database container of our own** in production: see [Shared Postgres](#shared-postgres).
- **Secrets:** `/opt/eactes/.env` (chmod 600), created once by `install.sh` with a generated database password.
- **Resources:** api capped at 384 MB / 1 CPU (Serial GC, heap = 60 % of the cap), web at 64 MB / 0.25 CPU.

## Shared Postgres

The API lives in mcp.e-actes.app's Postgres instance (container `legi-db-1`, database `legi`), in its own
schema:

| What | Value |
|---|---|
| role | `eactes` — login, no superuser/createdb/createrole, connection limit 10 |
| schema | `eactes`, owned by `eactes`; the role's `search_path` is `eactes` |
| Flyway | migrates `eactes` only; its history is `eactes.flyway_schema_history` (mcp's own history is `public.flyway_schema_history`, untouched) |
| network | the api container also joins `legi_default` (mcp's private network), never the edge |
| JDBC | `jdbc:postgresql://legi-db-1:5432/legi?currentSchema=eactes`, Hikari pool of 5 |

`install.sh` creates the role and the schema (idempotent; the password lives in `/opt/eactes/.env` and is
re-synced on each run). The role is granted nothing else: it cannot read mcp's tables
(`backend/src/test/.../SharedInstanceTests.java` and `scripts/ci_smoke.sh` check it). The reverse is not true:
mcp's `legi` user is the instance superuser.

Consequences of sharing:
- **mcp's stack must be running** before ours; `install.sh` checks it. Updating mcp (`up -d`, which recreates
  `legi-db-1`) is fine: the API reconnects on its own (Hikari), and readiness is DOWN meanwhile.
- **Do not `docker compose down` mcp's stack** while ours runs: Docker refuses to remove `legi_default` while our
  api is attached to it. Stop ours first (`cd /opt/eactes && docker compose stop api`).
- **Postgres major upgrades** are done with mcp's stack; the local `db` image in `docker-compose.yml` follows
  the same major (Dependabot ignores postgres majors).
- **Tuning** is mcp's (`docker-compose.yml` of that repo, sized for its import). Our load is tiny: 5 connections
  at most out of its 50.

## Install / update

Images come from GHCR (`ghcr.io/eflorent2020/eactes-api`, `ghcr.io/eflorent2020/eactes-web`), built by
`.github/workflows/build.yaml`. One idempotent script, run as root on the host; it fetches the compose files
and the Caddy site from GitHub, so the host needs no source checkout:

```bash
# from the repository root
ssh root@poney.pianoml.org 'bash -s' < deploy/install.sh                           # follow :main
ssh root@poney.pianoml.org 'EACTES_IMAGE_TAG=1.0.0 bash -s' < deploy/install.sh    # pin a release
```

It checks prerequisites (edge hook, network, Caddy container, DNS of `www.e-actes.app` and `api.e-actes.app`, mcp's Postgres
container and network), fetches `docker-compose.yml`, `docker-compose.prod.yml` and `deploy/caddy/www.caddy` at
`EACTES_REF` (default `main`), creates `.env` once (later runs only rewrite `EACTES_API_IMAGE` /
`EACTES_WEB_IMAGE`), creates the database role + schema, runs `docker compose pull && up -d --no-build`, waits
for every service to be healthy, installs the Caddy site (validate → reload, revert on failure) and checks the
public URLs. Then run the e2e workflow: `gh workflow run e2e.yaml --repo eflorent2020/e-actes.app`.

The GHCR packages are private by default on the first push: make them public (package settings), or
`docker login ghcr.io` on the host with a `read:packages` token.

Roll back by re-running with the previous `EACTES_IMAGE_TAG` (a release or `sha-<12>`). Migrations only move
forward: roll back across one only with a backup.

**DNS:** `www.e-actes.app` and `api.e-actes.app` A → 51.159.71.181 (done 2026-12-21). The apex `e-actes.app` still points to the
registrar (Gandi); to serve it from here, point it to the host and add a block to `deploy/caddy/www.caddy`:
`e-actes.app { redir https://www.e-actes.app{uri} 301 }`.

### Temporary private site (password gate)

`frontend/auth.caddy` (`basic_auth`, bcrypt, **test / test**) is baked into the web image and imported only when
`SITE_AUTH` points to it:

```bash
cd /opt/eactes
echo 'SITE_AUTH=/etc/caddy/auth.caddy' >> .env && docker compose up -d web    # private
sed -i '/^SITE_AUTH=/d' .env && docker compose up -d web                        # public again
```

Only the site is gated (`/healthz` stays open); `/api/*` is routed by the edge and stays public. Change the
password: `docker run --rm caddy:2.11.9-alpine caddy hash-password --plaintext '<pw>' --algorithm bcrypt
--bcrypt-cost 10`, put the hash in `frontend/auth.caddy`, rebuild.

## Operations

```bash
cd /opt/eactes
docker compose ps
docker compose logs -f api
docker exec -it legi-db-1 psql -U legi legi -c '\dt eactes.*'
# backup of our schema only
docker exec legi-db-1 pg_dump -U legi -d legi -n eactes -Fc > eactes-$(date +%F).dump
```

Health: `https://api.e-actes.app/healthz/readiness` (api + Postgres; also `www.e-actes.app/api/healthz/readiness`),
`/healthz/liveness` (process only; the container healthcheck uses `/api/healthz/liveness` inside the container).

## Removing it

```bash
rm /opt/pianoml/edge/caddy/sites/www.caddy
docker exec pianoml-edge-caddy-1 caddy validate --config /etc/caddy/Caddyfile \
  && docker exec pianoml-edge-caddy-1 caddy reload --config /etc/caddy/Caddyfile
cd /opt/eactes && docker compose down
# data: DROP SCHEMA eactes CASCADE; DROP ROLE eactes;   (in legi-db-1, after a pg_dump -n eactes)
```
