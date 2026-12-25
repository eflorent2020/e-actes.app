# Deployment (poney.pianoml.org)

The stack runs in `/opt/alex/app` (Compose project `eactes`) behind the host's shared edge Caddy, the same way as
mcp.alex-app.fr (`/opt/alex/alex_mcp`), the OCR API (`/opt/ocr`) and PianoML.

- **The edge is not ours.** `/opt/pianoml/edge/caddy/Caddyfile` (Ansible-managed by PianoML) ends with
  `import sites/*.caddy`. We only add `sites/www.caddy` (from `deploy/caddy/www.caddy`), then
  **`caddy validate` before `caddy reload`**: a broken site file blocks reloads for every site on the host.
- **No published ports** in production (`docker-compose.prod.yml`): published ports bypass the host
  firewall. `api` and `web` join the `pianoml-edge` network as `eactes-api` / `eactes-web`.
- **Two hosts:** `api.alex-app.fr/<path>` → `eactes-api:8080/api/<path>` (the public API host);
  `www.alex-app.fr/api/*` → `eactes-api:8080` (same-origin for the site), everything else → `eactes-web:8080`.
- **No database container of our own** in production: see [Shared Postgres](#shared-postgres).
- **Secrets:** `/opt/alex/app/.env` (chmod 600), created once by `install.sh` with a generated database password.
- **Resources:** api capped at 512 MB / 1 CPU (Serial GC, heap = 60 % of the cap; ~310 MB measured under 6
  concurrent logins, Argon2id taking 19 MiB per hash), web at 64 MB / 0.25 CPU.

## Shared Postgres

The API lives in mcp.alex-app.fr's Postgres instance (container `alex_mcp-db-1`, reachable as `legi-db-1` on the network `legi_default`; database `legi`), in its own
schema:

| What | Value |
|---|---|
| role | `eactes` — login, no superuser/createdb/createrole, connection limit 10 |
| schema | `eactes`, owned by `eactes`; the role's `search_path` is `eactes` |
| Flyway | migrates `eactes` only; its history is `eactes.flyway_schema_history` (mcp's own history is `alex_mcp.flyway_schema_history`, untouched) |
| network | the api container also joins `legi_default` (mcp's private network), never the edge |
| JDBC | `jdbc:postgresql://legi-db-1:5432/legi?currentSchema=eactes`, Hikari pool of 5 |

`install.sh` creates the role and the schema (idempotent; the password lives in `/opt/alex/app/.env` and is
re-synced on each run). The role is granted nothing else: it cannot read mcp's tables
(`backend/src/test/.../SharedInstanceTests.java` and `scripts/ci_smoke.sh` check it). The reverse is not true:
mcp's `legi` user is the instance superuser.

Consequences of sharing:
- **mcp's stack must be running** before ours; `install.sh` checks it. Updating mcp (`up -d`, which recreates
  `alex_mcp-db-1`) is fine: the API reconnects on its own (Hikari), and readiness is DOWN meanwhile.
- **Do not `docker compose down` mcp's stack** while ours runs: Docker refuses to remove `legi_default` while our
  api is attached to it. Stop ours first (`cd /opt/alex/app && docker compose stop api`).
- **Postgres major upgrades** are done with mcp's stack; the local `db` image in `docker-compose.yml` follows
  the same major (Dependabot ignores postgres majors).
- **Tuning** is mcp's (`docker-compose.yml` of that repo, sized for its import). Our load is tiny: 5 connections
  at most out of its 50.

## Install / update

Images come from GHCR (`ghcr.io/eflorent2020/alex-api`, `ghcr.io/eflorent2020/alex-web`), built by
`.github/workflows/build.yaml`. One idempotent script, run as root on the host; it fetches the compose files
and the Caddy site from GitHub, so the host needs no source checkout:

```bash
# from the repository root
ssh root@poney.pianoml.org 'bash -s' < deploy/install.sh                           # follow :main
ssh root@poney.pianoml.org 'ALEX_IMAGE_TAG=1.0.0 bash -s' < deploy/install.sh    # pin a release
```

It checks prerequisites (edge hook, network, Caddy container, DNS of `www.alex-app.fr` and `api.alex-app.fr`, mcp's Postgres
container and network), fetches `docker-compose.yml`, `docker-compose.prod.yml` and `deploy/caddy/www.caddy` at
`ALEX_REF` (default `main`), creates `.env` once (later runs only rewrite `ALEX_API_IMAGE` /
`ALEX_WEB_IMAGE`), creates the database role + schema, runs `docker compose pull && up -d --no-build`, waits
for every service to be healthy, installs the Caddy site (validate → reload, revert on failure) and checks the
public URLs. Then run the e2e workflow: `gh workflow run e2e.yaml --repo eflorent2020/e-actes.app`.

The GHCR packages are private by default on the first push: make them public (package settings), or
`docker login ghcr.io` on the host with a `read:packages` token.

Roll back by re-running with the previous `ALEX_IMAGE_TAG` (a release or `sha-<12>`). Migrations only move
forward: roll back across one only with a backup.

**DNS:** `www.alex-app.fr` and `api.alex-app.fr` A → 51.159.71.181. To serve the apex `alex-app.fr` from here too,
point it to the host and add a block to `deploy/caddy/www.caddy`: `alex-app.fr { redir https://www.alex-app.fr{uri} 301 }`.

### Accounts: emails, first admin, desktop app tokens

The API implements accounts (sign-up confirmed by email, login, lost password, deletion confirmed by email,
roles) and the desktop app's authorization server. Contract: `https://api.alex-app.fr/swagger-ui.html`
(source: `backend/src/main/resources/static/openapi.yaml`).

**Emails (Resend).** Until a key is configured, `ALEX_MAIL_MODE=disabled`: emails wait in `eactes.email_outbox`
(never in the logs) and leave once mail is enabled. To enable:
1. In Resend, add the domain `alex-app.fr` and copy the DNS records it gives (DKIM `resend._domainkey`, SPF/MX on
   the `send` subdomain) into Gandi; wait until Resend shows the domain verified.
2. Create an API key with "Sending access" restricted to `alex-app.fr`, then deploy with it once (it is kept in
   `/opt/alex/app/.env`, chmod 600, and never committed):
   ```bash
   ssh root@poney.pianoml.org 'RESEND_API_KEY=re_… bash -s' < deploy/install.sh
   ```
   This sets `ALEX_MAIL_MODE=resend`. Sender: `alex-app.fr <no-reply@alex-app.fr>` (`ALEX_MAIL_FROM`).
3. Follow: `docker compose logs -f api | grep mail:`; queue state:
   `docker exec alex_mcp-db-1 psql -U legi legi -c "select template, status, attempts, last_error from eactes.email_outbox order by id desc limit 20"`.

**Backup (closed beta).** The desktop app's encrypted backup is served by this API under `/backup/v1` (resource
`https://api.alex-app.fr/backup`, role `BACKUP_BETA`; the plugin's `BACKUP-SPEC.md`). An admin grants the role
(`PUT /admin/users/{id}/roles`) and a volume (`PUT /admin/users/{id}/backup-quota`). Plugin versions in force:
`ALEX_BACKUP_MIN_CLIENT_VERSION` (older plugins are refused, 426), and to announce a raise at least 14 days ahead,
`ALEX_BACKUP_NEXT_MIN_CLIENT_VERSION` with `ALEX_BACKUP_NEXT_MIN_CLIENT_VERSION_AT` (ISO instant). The backup tables
are protected by Row Level Security: a manual `psql` query as `eactes` sees no backup row unless it first runs
`SELECT set_config('eactes.user_id', '<account uuid>', false)`.

**First admin** (once, after that person registered and confirmed their address):
```bash
docker exec alex_mcp-db-1 psql -U legi legi \
  -c "UPDATE eactes.app_user SET roles = ARRAY['USER','ADMIN'] WHERE email = 'you@example.fr'"
```
Admins then grant `CUSTOMER` / `FREEBIE` through `PUT /admin/users/{id}/roles`.

**Desktop app tokens (for ocr and mcp).** Issuer `https://api.alex-app.fr`; public keys at
`https://api.alex-app.fr/.well-known/jwks.json` (ES256, rotated every 24 h, in memory only: an API restart
changes them, clients refresh). Audiences `https://ocr.alex-app.fr` (scope `ocr:convert`) and
`https://mcp.alex-app.fr` (scope `mcp:tools`), for roles `CUSTOMER` or `FREEBIE` (`eactes.oauth.resources` in
`application.yml`). What a service must check is listed in openapi.yaml (`/oauth/token`) and in the design notes:
`alg`=ES256 and `typ`=at+jwt, signature by `kid` from the JWKS, `iss`, `aud` = itself, `exp`, and the DPoP proof
bound by `cnf.jkt`.

### Temporary private site (password gate)

Locked while the site is being designed: `docker-compose.prod.yml` defaults `SITE_AUTH` to
`/etc/caddy/auth.caddy`, the `basic_auth` snippet baked into the web image from `frontend/auth.caddy`
(bcrypt, **test / test**). Those are mcp.alex-app.fr's own credentials — the hashed line is identical in the
two repositories, so one password opens both gates.

```bash
cd /opt/alex/app
echo 'SITE_AUTH=/dev/null' >> .env && docker compose up -d web    # open it, at launch
sed -i '/^SITE_AUTH=/d' .env && docker compose up -d web           # locked again (the default)
```

Only the pages are gated (`/healthz` stays open for the healthcheck, `/api/*` is routed by the edge and stays
public), so the API, `install.sh` and the e2e workflow still pass: both send `test:test` as soon as they see a
401. The repository is public and names those credentials — a design-phase keep-out, not a secret. Change the
password: `docker run --rm caddy:2.11.9-alpine caddy hash-password --plaintext '<pw>' --algorithm bcrypt
--bcrypt-cost 10`, put the hash in `frontend/auth.caddy`, the plaintext in `deploy/install.sh` and
`.github/workflows/e2e.yaml`, rebuild.

### Automatic deploy (systemd timer)

`deploy/autodeploy.sh` is installed as `/usr/local/sbin/eactes-autodeploy` by step 7 of `deploy/install.sh`,
together with `eactes-autodeploy.timer`, which wakes it every 3 minutes. A run pulls the images `.env` points
at, recreates only the services whose container does not run the image its tag now points to, waits for each of
them to be healthy, checks `/api/healthz/readiness`, writes `/var/lib/eactes-autodeploy/state.json` and drops the
replaced images. `flock` keeps a slow pull from overlapping the next tick.

**Only images move here.** Compose files, `.env`, the edge Caddy site and any configuration change still go
through `deploy/install.sh`. The stack follows `:main`, which `build.yaml` republishes only when a release or a
hotfix is merged to `main` (CONTRIBUTING.md): the timer deploys releases, not experiments. Pinning `X.Y.Z` in
`.env` freezes the host — a run then logs `up to date` and changes nothing.

```bash
systemctl start eactes-autodeploy.service                       # deploy now, without waiting for the tick
journalctl -u eactes-autodeploy.service -f                      # follow a run
DRY_RUN=1 /usr/local/sbin/eactes-autodeploy                     # pull and report, change nothing
echo 'ENABLED=0' >> /opt/alex/app/autodeploy.env                  # kill switch, no unit change
systemctl disable --now eactes-autodeploy.timer                 # stop checking entirely
```

A service that never becomes healthy leaves the run failed in the journal with the last 40 lines of that service,
and the state file keeps describing the last successful deploy.

## Operations

```bash
cd /opt/alex/app
docker compose ps
docker compose logs -f api
docker exec -it alex_mcp-db-1 psql -U legi legi -c '\dt eactes.*'
# backup of our schema only
docker exec alex_mcp-db-1 pg_dump -U legi -d legi -n eactes -Fc > eactes-$(date +%F).dump
```

Health: `https://api.alex-app.fr/healthz/readiness` (api + Postgres; also `www.alex-app.fr/api/healthz/readiness`),
`/healthz/liveness` (process only; the container healthcheck uses `/api/healthz/liveness` inside the container).

### Database backup

The database holds every mirror's journal, metadata and keyring: without it, the backup bucket is only orphaned
ciphertexts. It backs itself up every day at 3:00 (Paris) to a **dedicated** bucket (plugin's `BACKUP-SPEC.md` §10.2):
`deploy/db-backup.sh`, installed by `deploy/install.sh` as `/usr/local/sbin/eactes-db-backup` with
`eactes-db-backup.timer`. It dumps the `eactes` schema (`pg_dump -Fc`), checks the dump is readable, encrypts it with
`age`, uploads it with an S3-verified SHA-256, reads the stored size back, keeps 7 daily, 4 weekly (Sundays) and 12
monthly (1st) copies, and writes a heartbeat in `eactes.ops_job`. With `ALEX_DB_BACKUP_WATCH=true` in `.env`, the API
emails the admins at 6:00 if the backup of the day is missing. The rotation is tested over 400 days in CI
(`deploy/test-db-backup.sh`); the restoration once a month (`.github/workflows/restore-check.yaml`).

Set up once:

1. **Bucket** `eactes-db-backup-prod` (EU, versioning off), with a **lifecycle rule deleting objects older than 400
   days** (safety net if the job stops rotating), and two keys limited to this bucket: one read/write/delete for the
   host, one **read-only** for the monthly restore check. Neither the API nor the vault erasing task gets either.
2. **age key pair**, made on a workstation, never on the host: `age-keygen -o eactes-db-backup.key`. The public key
   (`age1…`) goes in the host's configuration; the private key is kept by the team in **two separate places**
   (password manager and offline copy). Without it, no backup can be read.
3. On the host: `apt install age`, then `/opt/alex/app/db-backup.env` (`chmod 600`):

   ```bash
   ALEX_DB_BACKUP_S3_ENDPOINT=https://s3.<provider>.eu
   ALEX_DB_BACKUP_S3_REGION=<region>
   ALEX_DB_BACKUP_S3_BUCKET=eactes-db-backup-prod
   ALEX_DB_BACKUP_S3_ACCESS_KEY=...
   ALEX_DB_BACKUP_S3_SECRET_KEY=...
   ALEX_DB_BACKUP_AGE_RECIPIENT=age1...
   ```

   then run `deploy/install.sh` again (it enables the timer once this file exists), `systemctl start
   eactes-db-backup.service` and check `journalctl -u eactes-db-backup.service`.
4. `ALEX_DB_BACKUP_WATCH=true` in `/opt/alex/app/.env`, `docker compose up -d api`. Autodeploy updates the images,
   **not** the compose files: after a release that changes `docker-compose*.yml` (new variables), run
   `deploy/install.sh` again, or the API never receives them.
5. GitHub repository secrets for the monthly check: `DB_BACKUP_S3_ENDPOINT`, `DB_BACKUP_S3_BUCKET`,
   `DB_BACKUP_S3_READ_ACCESS_KEY`, `DB_BACKUP_S3_READ_SECRET_KEY`, `DB_BACKUP_AGE_IDENTITY` (the private key: a third
   place; leave it out to keep the check manual). Then `gh workflow run restore-check.yaml`.

### Restoring the database

Maximum loss: 24 hours of service state; the files themselves are on the lawyers' computers and come back (below).

1. **Stop the API** (`docker compose stop api`): nothing must write meanwhile.
2. **Fetch and decrypt** the latest backup on a workstation holding the private key:
   `aws s3 cp s3://eactes-db-backup-prod/daily/<date>.dump.age . && age -d -i eactes-db-backup.key -o db.dump <date>.dump.age`.
3. **Check it** in a throwaway PostgreSQL first: `PGHOST=… scripts/db-restore-check.sh db.dump` (tables, commit
   chains, heads). Never restore a backup that fails this check.
4. **Keep the current state**: `docker exec alex_mcp-db-1 pg_dump -U legi -d legi -n eactes -Fc > before-restore.dump`.
5. **Restore** into the shared instance (our schema only):
   `docker exec -i alex_mcp-db-1 psql -U legi -d legi -c 'DROP SCHEMA eactes CASCADE'` then
   `docker exec -i alex_mcp-db-1 pg_restore -U legi -d legi --no-owner --role=eactes < db.dump`.
6. **Announce it to the devices**: `UPDATE eactes.backup_vault SET restored_at = now();` (as `legi`, which bypasses
   Row Level Security). Each device sees the head go back, stops without applying anything, and offers « republier
   l'état de ce poste » (recommended): the last 24 hours of changes go back to the mirrors.
7. **Start the API**, run the E2E workflow, watch the logs. Objects uploaded after the backup are unknown to the
   database: those claimed by a republishing device are adopted, the others erased by the daily reconciliation
   after 7 days.
8. A backup **older than 30 days** (weekly, monthly): objects it references may already be erased; run the daily
   upkeep by hand first and expect devices to republish the files it reports missing.

### Incident: S3 credentials leaked

The API's key can read and write the backup bucket but not delete; the erasing key can delete; the database backup
key reaches only its bucket. Contents are encrypted end to end: a leak exposes ciphertexts and sizes, not files.

1. **Revoke the leaked key at the provider at once**, create a new one with the same rights.
2. Put it in `/opt/alex/app/.env` (`ALEX_BACKUP_S3_*`, `ALEX_BACKUP_S3_GC_*`) or `/opt/alex/app/db-backup.env`,
   `docker compose up -d api` (or run the backup job).
3. Read the provider's access logs for the period: deletions or overwrites with the leaked key? A deleted object is
   reported by the daily reconciliation (`expected object(s) missing` in the API log): the devices republish what
   they hold (`BACKUP-SPEC.md` §10.2, step 8 above).
4. Record the incident (date, key, exposure, actions). Personal data exposed in clear (database backup decrypted)
   is a data breach: notify the CNIL within 72 hours (GDPR art. 33).

### Request: erase an account

The lawyer deletes the account from the site (email confirmation, link valid 30 minutes): the database rows go at once
and the mirror's S3 prefix is queued for erasing (`backup_purge`, done within minutes). If they cannot (no access):
verify the request comes from the account holder (reply from the account's address), then as admin
`DELETE FROM eactes.app_user WHERE id = …` is **not** enough (the S3 prefix would stay): use the site's flow on their
behalf, or insert the prefix in `eactes.backup_purge` in the same transaction. Database backups made before keep the
account until they rotate out (at most 12 months for monthly copies); a restoration must re-erase it: keep the list of
erased account ids for that purpose (`ACCOUNT_DELETED` emails, outbox).

## Removing it

```bash
rm /opt/pianoml/edge/caddy/sites/www.caddy
docker exec pianoml-edge-caddy-1 caddy validate --config /etc/caddy/Caddyfile \
  && docker exec pianoml-edge-caddy-1 caddy reload --config /etc/caddy/Caddyfile
cd /opt/alex/app && docker compose down
# data: DROP SCHEMA eactes CASCADE; DROP ROLE eactes;   (in alex_mcp-db-1, after a pg_dump -n eactes)
```
