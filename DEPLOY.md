# Deployment (poney.pianoml.org)

The stack runs in `/opt/alex/alex_app` (Compose project `alex`) behind the host's shared edge Caddy, the same way as
mcp.alex-app.fr (`/opt/alex/alex_mcp`), the OCR API (`/opt/ocr`) and PianoML.

- **The edge is not ours.** `/opt/pianoml/edge/caddy/Caddyfile` (Ansible-managed by PianoML) ends with
  `import sites/*.caddy`. We only add `sites/www.caddy` (from `deploy/caddy/www.caddy`), then
  **`caddy validate` before `caddy reload`**: a broken site file blocks reloads for every site on the host.
- **No published ports** in production (`docker-compose.prod.yml`): published ports bypass the host
  firewall. `api` and `web` join the `pianoml-edge` network as `alex-api` / `alex-web`.
- **Two hosts:** `api.alex-app.fr/<path>` → `alex-api:8080/api/<path>` (the public API host);
  `www.alex-app.fr/api/*` → `alex-api:8080` (same-origin for the site), everything else → `alex-web:8080`.
- **No database container of our own** in production: see [Shared Postgres](#shared-postgres).
- **Secrets:** `/opt/alex/alex_app/.env` (chmod 600), created once by `install.sh` with a generated database password.
- **Resources:** api capped at 512 MB / 1 CPU (Serial GC, heap = 60 % of the cap; ~310 MB measured under 6
  concurrent logins, Argon2id taking 19 MiB per hash), web at 64 MB / 0.25 CPU.

## Shared Postgres

The API lives in mcp.alex-app.fr's Postgres instance (container `alex_mcp-db-1`, reachable as `legi-db-1` on the network `legi_default`; database `legi`), in its own
schema:

| What | Value |
|---|---|
| role | `alex` — login, no superuser/createdb/createrole, connection limit 10 |
| schema | `alex`, owned by `alex`; the role's `search_path` is `alex` |
| Flyway | migrates `alex` only; its history is `alex.flyway_schema_history` (mcp's own history is `alex_mcp.flyway_schema_history`, untouched) |
| network | the api container also joins `legi_default` (mcp's private network), never the edge |
| JDBC | `jdbc:postgresql://legi-db-1:5432/legi?currentSchema=alex`, Hikari pool of 5 |

`install.sh` creates the role and the schema (idempotent; the password lives in `/opt/alex/alex_app/.env` and is
re-synced on each run). The role is granted nothing else: it cannot read mcp's tables
(`backend/src/test/.../SharedInstanceTests.java` and `scripts/ci_smoke.sh` check it). The reverse is not true:
mcp's `legi` user is the instance superuser.

Consequences of sharing:
- **mcp's stack must be running** before ours; `install.sh` checks it. Updating mcp (`up -d`, which recreates
  `alex_mcp-db-1`) is fine: the API reconnects on its own (Hikari), and readiness is DOWN meanwhile.
- **Do not `docker compose down` mcp's stack** while ours runs: Docker refuses to remove `legi_default` while our
  api is attached to it. Stop ours first (`cd /opt/alex/alex_app && docker compose stop api`).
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

**Emails (Resend).** Until a key is configured, `ALEX_MAIL_MODE=disabled`: emails wait in `alex.email_outbox`
(never in the logs) and leave once mail is enabled. To enable:
1. In Resend, add the domain `alex-app.fr` and copy the DNS records it gives (DKIM `resend._domainkey`, SPF/MX on
   the `send` subdomain) into Gandi; wait until Resend shows the domain verified.
2. Create an API key with "Sending access" restricted to `alex-app.fr`, then deploy with it once (it is kept in
   `/opt/alex/alex_app/.env`, chmod 600, and never committed):
   ```bash
   ssh root@poney.pianoml.org 'RESEND_API_KEY=re_… bash -s' < deploy/install.sh
   ```
   This sets `ALEX_MAIL_MODE=resend`. Sender: `alex-app.fr <no-reply@alex-app.fr>` (`ALEX_MAIL_FROM`).
3. Follow: `docker compose logs -f api | grep mail:`; queue state:
   `docker exec alex_mcp-db-1 psql -U legi legi -c "select template, status, attempts, last_error from alex.email_outbox order by id desc limit 20"`.

**Backup (closed beta).** The desktop app's encrypted backup is served by this API under `/backup/v1` (resource
`https://api.alex-app.fr/backup`, role `BACKUP_BETA`; the plugin's `BACKUP-SPEC.md`). An admin grants the role
(`PUT /admin/users/{id}/roles`) and a volume (`PUT /admin/users/{id}/backup-quota`). Plugin versions in force:
`ALEX_BACKUP_MIN_CLIENT_VERSION` (older plugins are refused, 426), and to announce a raise at least 14 days ahead,
`ALEX_BACKUP_NEXT_MIN_CLIENT_VERSION` with `ALEX_BACKUP_NEXT_MIN_CLIENT_VERSION_AT` (ISO instant). The backup tables
are protected by Row Level Security: a manual `psql` query as `alex` sees no backup row unless it first runs
`SELECT set_config('alex.user_id', '<account uuid>', false)`.

**First admin** (once, after that person registered and confirmed their address):
```bash
docker exec alex_mcp-db-1 psql -U legi legi \
  -c "UPDATE alex.app_user SET roles = ARRAY['USER','ADMIN'] WHERE email = 'you@example.fr'"
```
Admins then grant `CUSTOMER` / `FREEBIE` through `PUT /admin/users/{id}/roles`.

**Admins' second factor (TOTP).** Every `/admin/**` route needs the code of an authenticator app
(`backend/CONCEPTION-admin-otp.md`). After the first login, an admin opens "Sécurité du compte" on the site, scans
the QR code and keeps the 10 recovery codes. The secrets are encrypted with `ALEX_OTP_MASTER_KEY` (generated once
in `.env` by `install.sh`; changing it forces every admin to enrol again). A lost phone without recovery codes:
another admin resets it (`DELETE /admin/users/{id}/otp`). **Only one admin**, from the host:
```bash
docker exec alex_mcp-db-1 psql -U legi legi <<'SQL'
BEGIN;
DELETE FROM alex.user_otp_recovery_code WHERE user_id = (SELECT id FROM alex.app_user WHERE email = 'you@example.fr');
DELETE FROM alex.user_otp WHERE user_id = (SELECT id FROM alex.app_user WHERE email = 'you@example.fr');
DELETE FROM alex.user_session WHERE user_id = (SELECT id FROM alex.app_user WHERE email = 'you@example.fr');
INSERT INTO alex.admin_event (admin_id, target, action, detail)
SELECT id, 'user:' || id, 'OTP_RESET_FROM_HOST', '{"by":"host"}' FROM alex.app_user WHERE email = 'you@example.fr';
COMMIT;
SQL
```
then log in and enrol again.

**Model router (configuration).** Admins configure providers, their API keys (2 or 3 per provider, write-only,
encrypted with `ALEX_LLM_MASTER_KEY`, generated once in `.env`), routes, AI plans, exchange rates and runtime
settings through `/admin/llm/**` and `/admin/settings` (`backend/CONCEPTION-model-router.md` §5.4). Rotating a
provider key without downtime: add the new key, test it (`POST …/keys/{id}/test`), give it rank 1, then remove the
old one. `/llm/v1/**` is open (metering deployed); `ALEX_LLM_ENABLED=false` closes it. Long streams, proxies and
key rotation: see *Model router: long streams, proxies, keys* below.

**Billing (account purchases).** Payments are off in production (`ALEX_PAYMENT_PROVIDER=disabled`) until Stripe is
configured (below); locally `docker-compose.yml` runs the fake provider (`/api/payments/fake/checkout/…`: Pay / Refuse /
Abandon, no money). Before opening sales: enter the seller's identity (`POST /admin/billing/seller`, check the specimen
`POST /admin/billing/seller/preview`), the products and prices (`backend/CONCEPTION-facturation.md` §F19). Invoices are
Factur-X, numbered without gaps, immutable (a credit note corrects them). `ALEX_BILLING_MASTER_KEY` (generated once in
`.env`) encrypts the e-invoicing platform's credentials. Backups are open to `CUSTOMER` (subscribers) and kept 30 days
after a subscription ends.

**Stripe (payments, lot 8).** The adapter speaks Stripe's HTTP API directly (no SDK), API version pinned in the code
(`StripeProvider.API_VERSION`, `2026-12-16.endive`); the webhook endpoint must use the same version. Stripe only
collects: alex-app.fr issues the invoices (Factur-X).

**Two channels side by side** (MODOP-Stripe.md): **live** (`ALEX_PAYMENT_PROVIDER`, `ALEX_PAYMENT_SECRET_KEY`,
`ALEX_PAYMENT_WEBHOOK_SECRET`, `ALEX_STRIPE_PORTAL_CONFIGURATION`, webhook `…/payments/webhook/stripe`) for every
account, **test** (`ALEX_PAYMENT_TEST_PROVIDER`, `ALEX_PAYMENT_TEST_SECRET_KEY`, `ALEX_PAYMENT_TEST_WEBHOOK_SECRET`,
`ALEX_STRIPE_TEST_PORTAL_CONFIGURATION`, webhook `…/payments/webhook/stripe-test`) for the billing testers (ADMIN,
BILLING_TESTER). Each channel is `stripe`, `fake` or `disabled`; the steps below apply to each Stripe account.

1. *Restricted key* (Developers → API keys → Create restricted key), `rk_live_…` on the live channel, `rk_test_…` on
   the test one (the API refuses to start otherwise), with **write**: Products, Prices, Customers, Checkout Sessions,
   Subscriptions, Subscription schedules, Refunds, Customer portal; **read**: Events, Webhook endpoints. Nothing else.
2. *Products and prices* follow our catalogue: a price added in the admin gets its Stripe price on each channel
   (product id = our code, **amount VAT included**, `tax_behavior=inclusive`, Stripe Tax off, lookup key
   `alex-<price id>`), archived when deactivated; `POST /admin/billing/catalog/reconcile` creates what is missing and
   compares; `POST /admin/billing/prices/{id}/check` per channel. The trial is set by our checkout (`trial_days`).
3. *Webhook endpoint* (one per account: `…/payments/webhook/stripe` live, `…/payments/webhook/stripe-test` test),
   API version as above, events:
   `checkout.session.completed`, `checkout.session.expired`, `checkout.session.async_payment_succeeded`,
   `checkout.session.async_payment_failed`, `customer.subscription.created`, `customer.subscription.updated`
   (a cancellation asked or withdrawn in the portal), `customer.subscription.deleted`,
   `invoice.paid`, `invoice.payment_failed`, `invoice.payment_action_required`, `charge.refunded`,
   `charge.dispute.created`, `charge.dispute.closed`, `payment_intent.processing`. Its signing secret is the
   channel's `…WEBHOOK_SECRET`. `POST /admin/billing/provider/test` checks each channel's endpoint, version, events.
4. *Stripe's own documents off*: Settings → Customer emails: no receipts for successful payments or refunds, no
   invoice emails; Billing → Subscriptions: no "send invoices" emails. Customer portal configuration with **invoice
   history disabled**, payment method update and cancellation (at period end) enabled; its id in the channel's
   `…PORTAL_CONFIGURATION`.
5. *Retries and SCA*: Billing → Revenue recovery: Smart Retries within the grace period
   (`billing.subscription.grace-period`, 14 days), "cancel the subscription" after the last attempt; 3-D Secure emails
   off (we send `BILLING_PAYMENT_ACTION_REQUIRED` with Stripe's hosted link). Card and SEPA Debit enabled (Settings →
   Payment methods): the checkout offers only `ALEX_STRIPE_PAYMENT_METHODS`, whatever else the account allows.
6. *Public business details* (Settings → Business → Public details), what Stripe shows on the payment page, the
   customer's emails and the bank statement: terms of service `https://www.alex-app.fr/conditions-generales`, privacy
   policy `https://www.alex-app.fr/confidentialite`, support email `support@alex-app.fr` and phone (the firm's),
   statement descriptor `ALEX-APP.FR`. The site's checkbox records the accepted version (`BillingTerms.VERSION`, in
   the order's or the subscription's buyer snapshot); once the terms URL is set, `ALEX_STRIPE_TERMS_CONSENT=true`
   also asks for it on Stripe's page (`consent_collection`; without the URL Stripe refuses the session).
7. `.env`: the channel's variables, then `docker compose up -d api`, then `catalog/reconcile` and `provider/test`.

*Test channel end to end, locally* (after changing the adapter): `ALEX_PAYMENT_TEST_PROVIDER=stripe`, a test key
(`rk_test_…`) and the Stripe CLI relaying the events to the local API:
`stripe listen --forward-to localhost:8095/api/payments/webhook/stripe-test` (its `whsec_…`
as `ALEX_PAYMENT_TEST_WEBHOOK_SECRET`; the relay sends the events in the account's default API version, which must be
`StripeProvider.API_VERSION`: Workbench → Overview). Then run the sales page's journeys with Stripe's test cards (`4242…` paid,
`4000 0027 6000 3184` 3-D Secure, `4000 0000 0000 0341` declined after attach, SEPA `FR1420041010050500013M02606`),
`stripe trigger` for disputes, and Test clocks to end a trial or renew a period; every step must show the same
states, rights, invoices and emails as the fake provider's tests (`BillingFlowTests`).

**Desktop app tokens (for ocr and mcp).** Issuer `https://api.alex-app.fr`; public keys at
`https://api.alex-app.fr/.well-known/jwks.json` (ES256, rotated every 24 h, in memory only: an API restart
changes them, clients refresh). Audiences `https://ocr.alex-app.fr` (scope `ocr:convert`) and
`https://mcp.alex-app.fr` (scope `mcp:tools`), for roles `CUSTOMER` or `FREEBIE` (`alex.oauth.resources` in
`application.yml`). What a service must check is listed in openapi.yaml (`/oauth/token`) and in the design notes:
`alg`=ES256 and `typ`=at+jwt, signature by `kid` from the JWKS, `iss`, `aud` = itself, `exp`, and the DPoP proof
bound by `cnf.jkt`.

### Automatic deploy (systemd timer)

`deploy/autodeploy.sh` is installed as `/usr/local/sbin/alex-app-autodeploy` by step 7 of `deploy/install.sh`,
together with `alex-app-autodeploy.timer`, which wakes it every 3 minutes. A run pulls the images `.env` points
at, recreates only the services whose container does not run the image its tag now points to, waits for each of
them to be healthy, checks `/api/healthz/readiness`, writes `/var/lib/alex-app-autodeploy/state.json` and drops the
replaced images. `flock` keeps a slow pull from overlapping the next tick.

**Only images move here.** Compose files, `.env`, the edge Caddy site and any configuration change still go
through `deploy/install.sh`. The stack follows `:main`, which `build.yaml` republishes only when a release or a
hotfix is merged to `main` (CONTRIBUTING.md): the timer deploys releases, not experiments. Pinning `X.Y.Z` in
`.env` freezes the host — a run then logs `up to date` and changes nothing.

```bash
systemctl start alex-app-autodeploy.service                       # deploy now, without waiting for the tick
journalctl -u alex-app-autodeploy.service -f                      # follow a run
DRY_RUN=1 /usr/local/sbin/alex-app-autodeploy                     # pull and report, change nothing
echo 'ENABLED=0' >> /opt/alex/alex_app/autodeploy.env                  # kill switch, no unit change
systemctl disable --now alex-app-autodeploy.timer                 # stop checking entirely
```

A service that never becomes healthy leaves the run failed in the journal with the last 40 lines of that service,
and the state file keeps describing the last successful deploy.

## Operations

```bash
cd /opt/alex/alex_app
docker compose ps
docker compose logs -f api
docker exec -it alex_mcp-db-1 psql -U legi legi -c '\dt alex.*'
# backup of our schema only
docker exec alex_mcp-db-1 pg_dump -U legi -d legi -n alex -Fc > alex-$(date +%F).dump
```

Health: `https://api.alex-app.fr/healthz/readiness` (api + Postgres; also `www.alex-app.fr/api/healthz/readiness`),
`/healthz/liveness` (process only; the container healthcheck uses `/api/healthz/liveness` inside the container).

### Model router: long streams, proxies, keys

Reasoning models may stay silent for minutes before answering; every hop must outlast the one it protects
(`backend/CONCEPTION-model-router.md` §11):

| Hop | Setting | Value |
|---|---|---|
| Provider → API | `llm_provider.timeout_*` (admin) | headers 20 s, first byte 300 s, idle 120 s |
| A whole request | `llm.max-duration` (`/admin/settings`) | 10 min |
| Keep-alive to the client | `llm.sse-keepalive` | `: keep-alive` every 15 s |
| Spring MVC async | `spring.mvc.async.request-timeout` | 11 min |
| Edge Caddy (`deploy/caddy/www.caddy`) | `/api/llm/*` on www and api | no compression, `flush_interval -1`, `response_header_timeout 11m`, `stream_close_delay 11m`, body ≤ 4 MB |
| Graceful shutdown | `spring.lifecycle.timeout-per-shutdown-phase` / `stop_grace_period` | 2 min / 150 s |

- **`caddy reload`** (install, autodeploy, any site of the host) keeps the streams in flight up to 11 minutes
  (`stream_close_delay`); the old config's connections close when they end. Always `caddy validate` first.
- **A deployment of the API** refuses new AI requests (503 `server_restarting`, retryable), lets the streams in
  flight go on for 100 s, then ends those still open with a last `server_restarting` error event (billed as
  estimated). Deploy outside busy hours when possible.
- The edge's global options are PianoML's: there must be no `servers { timeouts { write … } }` under 11 minutes.
- Locally, `frontend/Caddyfile` applies the same rules to its `/api/llm/*` hop, so `docker compose` behaves as
  production.

**nginx** (if a host or a customer puts one in front): its defaults (60 s read timeout, buffering, gzip) break long
streams. Reference block:

```nginx
location /api/llm/ {
    proxy_pass http://alex-api:8080;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;

    proxy_buffering off;          # SSE: relay each event at once (the API also sends X-Accel-Buffering: no)
    proxy_cache off;
    gzip off;                     # never compress the stream
    chunked_transfer_encoding on;

    proxy_connect_timeout 5s;
    proxy_read_timeout 660s;      # ≥ the longest request (default: 60 s)
    proxy_send_timeout 660s;
    send_timeout 660s;

    client_max_body_size 4m;
}
```

**Environment** (`.env`; everything else is configured through the admin API):

| Variable | Default | Role |
|---|---|---|
| `ALEX_LLM_ENABLED` | `true` | `false` closes `/llm/v1/**` (the rest of the API is unchanged) |
| `ALEX_LLM_MASTER_KEY` | generated by `install.sh` | AES-256-GCM key of the providers' API keys |
| `ALEX_OTP_MASTER_KEY` | generated by `install.sh` | AES-256-GCM key of the admins' TOTP secrets |
| `ALEX_BILLING_MASTER_KEY` | generated by `install.sh` | AES-256-GCM key of the e-invoicing platform's credentials |
| `ALEX_PAYMENT_PROVIDER` | `disabled` (prod), `fake` (local) | `fake`, `stripe` or `disabled` |
| `ALEX_STRIPE_PORTAL_CONFIGURATION` | — | Stripe customer portal configuration (invoice history hidden) |
| `ALEX_STRIPE_TERMS_CONSENT` | `false` | `true`: Stripe's payment page also asks to accept the terms (URL set in Stripe first) |
| `ALEX_STRIPE_PAYMENT_METHODS` | `card,sepa_debit` | the means of payment on Stripe's page (CGUV art. 4.2), each enabled in Stripe |
| `ALEX_STRIPE_WEBHOOK_URL` | `https://api.alex-app.fr/payments/webhook/stripe` | checked by the provider's health check |
| `ALEX_PAYMENT_SECRET_KEY` | — | the provider's secret key, **restricted rights** |
| `ALEX_PAYMENT_WEBHOOK_SECRET` | — | the signing secret of `POST /api/payments/webhook/{provider}` |
| `ALEX_PAYMENT_FAKE_ALLOWED` | `false` (prod, forced), `true` (local) | allows the `fake` provider (pays without money): development and tests only |
| `ALEX_PAYMENT_TEST_PROVIDER` | `disabled` (prod), `fake` (local) | the test channel (billing testers): `fake`, `stripe` or `disabled` |
| `ALEX_PAYMENT_TEST_SECRET_KEY` | — | the Stripe test account's key (`rk_test_…`) |
| `ALEX_PAYMENT_TEST_WEBHOOK_SECRET` | — | the signing secret of `POST /api/payments/webhook/stripe-test` |
| `ALEX_STRIPE_TEST_PORTAL_CONFIGURATION` | — | the test account's customer portal configuration |

**Rotating keys**

- *A provider's API key* (no downtime): add the new key (`POST /admin/llm/providers/{id}/keys`, write-only), test it
  (`POST …/keys/{keyId}/test`), give it rank 1, then remove the old one. Two or three keys per provider keep a spare.
- *A customer's or a device's `alx_` key*: the customer revokes it from `/compte/assistant-ia` (shown once at
  creation); a device key is rotated by the desktop app (`POST /desktop/llm/v1/key`) and revoked with the device.
  An admin revokes from `/admin/users/{id}/llm-keys`.
- *The payment webhook secret*: roll it at the provider (both secrets valid for a while), set the new one in `.env`,
  `docker compose up -d api`; events refused meanwhile (400) are sent again by the provider.
- *The master keys* (`ALEX_LLM_MASTER_KEY`, `ALEX_OTP_MASTER_KEY`, `ALEX_BILLING_MASTER_KEY`) are never changed in
  place: the stored secrets would not decrypt. If one leaks: set a new key, then re-enter every secret it protected
  (providers' API keys; the admins enrol their second factor again; the e-invoicing credentials).

### Database backup

The database holds every mirror's journal, metadata and keyring: without it, the backup bucket is only orphaned
ciphertexts. It backs itself up every day at 3:00 (Paris) to a **dedicated** bucket (plugin's `BACKUP-SPEC.md` §10.2):
`deploy/db-backup.sh`, installed by `deploy/install.sh` as `/usr/local/sbin/alex-db-backup` with
`alex-db-backup.timer`. It dumps the `alex` schema (`pg_dump -Fc`), checks the dump is readable, encrypts it with
`age`, uploads it with an S3-verified SHA-256, reads the stored size back, keeps 7 daily, 4 weekly (Sundays) and 12
monthly (1st) copies, and writes a heartbeat in `alex.ops_job`. With `ALEX_DB_BACKUP_WATCH=true` in `.env`, the API
emails the admins at 6:00 if the backup of the day is missing. The rotation is tested over 400 days in CI
(`deploy/test-db-backup.sh`); the restoration once a month (`.github/workflows/restore-check.yaml`).

Set up once:

1. **Bucket** `alex-db-backup-prod` (EU, versioning off), with a **lifecycle rule deleting objects older than 400
   days** (safety net if the job stops rotating), and two keys limited to this bucket: one read/write/delete for the
   host, one **read-only** for the monthly restore check. Neither the API nor the vault erasing task gets either.
2. **age key pair**, made on a workstation, never on the host: `age-keygen -o alex-db-backup.key`. The public key
   (`age1…`) goes in the host's configuration; the private key is kept by the team in **two separate places**
   (password manager and offline copy). Without it, no backup can be read.
3. On the host: `apt install age`, then `/opt/alex/alex_app/db-backup.env` (`chmod 600`):

   ```bash
   ALEX_DB_BACKUP_S3_ENDPOINT=https://s3.<provider>.eu
   ALEX_DB_BACKUP_S3_REGION=<region>
   ALEX_DB_BACKUP_S3_BUCKET=alex-db-backup-prod
   ALEX_DB_BACKUP_S3_ACCESS_KEY=...
   ALEX_DB_BACKUP_S3_SECRET_KEY=...
   ALEX_DB_BACKUP_AGE_RECIPIENT=age1...
   ```

   then run `deploy/install.sh` again (it enables the timer once this file exists), `systemctl start
   alex-db-backup.service` and check `journalctl -u alex-db-backup.service`.
4. `ALEX_DB_BACKUP_WATCH=true` in `/opt/alex/alex_app/.env`, `docker compose up -d api`. Autodeploy updates the images,
   **not** the compose files: after a release that changes `docker-compose*.yml` (new variables), run
   `deploy/install.sh` again, or the API never receives them.
5. GitHub repository secrets for the monthly check: `DB_BACKUP_S3_ENDPOINT`, `DB_BACKUP_S3_BUCKET`,
   `DB_BACKUP_S3_READ_ACCESS_KEY`, `DB_BACKUP_S3_READ_SECRET_KEY`, `DB_BACKUP_AGE_IDENTITY` (the private key: a third
   place; leave it out to keep the check manual). Then `gh workflow run restore-check.yaml`.

### Restoring the database

Maximum loss: 24 hours of service state; the files themselves are on the lawyers' computers and come back (below).

1. **Stop the API** (`docker compose stop api`): nothing must write meanwhile.
2. **Fetch and decrypt** the latest backup on a workstation holding the private key:
   `aws s3 cp s3://alex-db-backup-prod/daily/<date>.dump.age . && age -d -i alex-db-backup.key -o db.dump <date>.dump.age`.
3. **Check it** in a throwaway PostgreSQL first: `PGHOST=… scripts/db-restore-check.sh db.dump` (tables, commit
   chains, heads). Never restore a backup that fails this check.
4. **Keep the current state**: `docker exec alex_mcp-db-1 pg_dump -U legi -d legi -n alex -Fc > before-restore.dump`.
5. **Restore** into the shared instance (our schema only):
   `docker exec -i alex_mcp-db-1 psql -U legi -d legi -c 'DROP SCHEMA alex CASCADE'` then
   `docker exec -i alex_mcp-db-1 pg_restore -U legi -d legi --no-owner --role=alex < db.dump`.
6. **Announce it to the devices**: `UPDATE alex.backup_vault SET restored_at = now();` (as `legi`, which bypasses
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
2. Put it in `/opt/alex/alex_app/.env` (`ALEX_BACKUP_S3_*`, `ALEX_BACKUP_S3_GC_*`) or `/opt/alex/alex_app/db-backup.env`,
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
`DELETE FROM alex.app_user WHERE id = …` is **not** enough (the S3 prefix would stay): use the site's flow on their
behalf, or insert the prefix in `alex.backup_purge` in the same transaction. Database backups made before keep the
account until they rotate out (at most 12 months for monthly copies); a restoration must re-erase it: keep the list of
erased account ids for that purpose (`ACCOUNT_DELETED` emails, outbox).

### Remote assistance (RustDesk)

Customers ask for a session from their account (Mon compte → Aide): RustDesk ID, reason, consent. The administrators
are emailed; one of them takes the request in the console (/admin/assistance), which opens RustDesk on their computer
(`rustdesk://connection/new/<id>`) and logs the start and the end (admin_event `assistance.start` / `assistance.end`).

- **Server**: RustDesk OSS (`deploy/rustdesk/compose.yml`, installed as `/opt/alex/rustdesk/compose.yml`, project
  `alex_rustdesk`, host network): `hbbs` (IDs, 21115-21116) and `hbbr` (relay, 21117), started with `-k _`: the key
  pair is generated in `/opt/alex/rustdesk/data` on first start and required (a client without the public key is
  refused). The relay is capped (40 Mb/s in all, 8 per session). Firewall: 21115-21117/tcp and 21116/udp, in
  piano-ml's Ansible (`group_vars/poney`).
- **Client**: the official Windows client, unmodified, in `/opt/alex/rustdesk/client/rustdesk.exe` (sha256 checked
  against the GitHub release), mounted read-only in the API and served to signed-in customers as
  `rustdesk-host=<host>,key=<key>.exe` (RustDesk reads its server from its file name).
- **.env**: `ALEX_ASSISTANCE_HOST=alex-app.fr`, `ALEX_ASSISTANCE_KEY=<content of data/id_ed25519.pub>`,
  `ALEX_ASSISTANCE_CLIENT_VERSION`. Without a key the feature is off. The key must not contain `/` (file name).
- **Update the client**: download the new `rustdesk-<v>-x86_64.exe`, check its sha256 (GitHub release digest), replace
  `rustdesk.exe`, set `ALEX_ASSISTANCE_CLIENT_VERSION`, restart the API.
- **Key leaked** (strangers relaying through the server): stop the project, delete `data/id_ed25519*`, start it again
  (new key), update `ALEX_ASSISTANCE_KEY`, restart the API; clients download the client again.
- **Administrator's computer**: RustDesk installed and set to the same server (ID server `alex-app.fr`, key above).

## Removing it

```bash
rm /opt/pianoml/edge/caddy/sites/www.caddy
docker exec pianoml-edge-caddy-1 caddy validate --config /etc/caddy/Caddyfile \
  && docker exec pianoml-edge-caddy-1 caddy reload --config /etc/caddy/Caddyfile
cd /opt/alex/alex_app && docker compose down
# data: DROP SCHEMA alex CASCADE; DROP ROLE alex;   (in alex_mcp-db-1, after a pg_dump -n alex)
```
