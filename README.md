# www.alex-app.fr

Monorepo of the www.alex-app.fr site and its API.

| Directory | What |
|---|---|
| [`backend/`](backend/) | API, Spring Boot 4.2 / Java 25, Flyway migrations → https://api.alex-app.fr (and `www…/api`) |
| [`frontend/`](frontend/) | site, Angular 22 + AnalogJS 3 (file routes, pre-rendered to static HTML, served by Caddy) |
| [`deploy/`](deploy/) | edge Caddy site file, host install script |
| [`scripts/`](scripts/) | CI image smoke test |
| [`.github/`](.github/) | CI/CD workflows, Dependabot |

```
Internet ─443─► edge Caddy (shared, /opt/pianoml/edge; TLS + Let's Encrypt)
                  │ sites/www.caddy
                  ├─ api.alex-app.fr/*  → alex-api:8080/api/*  (public API host)
                  └─ www.alex-app.fr
                       ├─ /api/*  → alex-api:8080  (Spring Boot)
                       │              └─ alex_mcp-db-1:5432 (alias legi-db-1), database legi, schema alex
                       │                 (mcp.alex-app.fr's Postgres, shared; network legi_default)
                       └─ /*      → alex-web:8080  (Caddy, Analog static pages)
```

The API has its own host, https://api.alex-app.fr (`/healthz`, …: the edge prefixes `/api`), and the site
also reaches it same-origin under `/api` (no CORS). In production the API has no database of its own:
it owns the `alex` schema of mcp.alex-app.fr's Postgres instance, through a dedicated role that cannot
read anything else ([DEPLOY.md](DEPLOY.md#shared-postgres)).

Accounts, the website session and the desktop app's tokens for ocr and mcp: [DESIGN.md](DESIGN.md).

## Local

```bash
cp .env.example .env              # COMPOSE_PROFILES=localdb: a small Postgres of our own
docker compose up -d --build
curl localhost:8095/api/healthz/readiness    # api: {"status":"UP"} once Postgres is up
open http://localhost:8085                   # web (also forwards /api/* to the api)
```

The backup's encrypted objects go to a local Garage (`garage`, profile `localdb`, S3-compatible; MinIO no longer
publishes images). Initialise it once, then put the two printed secrets in `.env` and restart the api:

```bash
./scripts/garage-init.sh                     # layout, keys, bucket alex-backup-dev
docker compose up -d api
```

The local Postgres (`db`, profile `localdb`) is tuned for low use: 32 MB shared buffers, 20 connections,
no parallel workers, no JIT, capped at 192 MB / 0.5 CPU (~30 MB at rest). Same major as production.

Without Docker for the apps:

```bash
docker compose up -d db                       # Postgres on 127.0.0.1:5433
cd backend && ./mvnw spring-boot:run          # http://localhost:8080/api/
cd frontend && npm install && npm start       # http://localhost:4200, /api proxied to 127.0.0.1:8095
                                              #   (ALEX_API_PROXY=http://127.0.0.1:8080 for spring-boot:run)
```

- **Backend tests:** `cd backend && ./mvnw verify` (Testcontainers: needs Docker).
- **Frontend:** `npm run build` pre-renders every route listed in `src/app/routes.ts` to `dist/analog/public`.
  A page under `src/app/pages/` that is not listed there is not pre-rendered, and answers 404 in production.
- **API contract:** `backend/src/main/resources/static/openapi.yaml`, served with Swagger UI at
  `/api/swagger-ui.html` (production: https://api.alex-app.fr/swagger-ui.html). `SpecContractTests` fails when a
  controller and the spec disagree.
- **Emails locally** are printed to the API log, links included (`ALEX_MAIL_MODE=log` in docker-compose.yml).
- **Database changes:** a new `backend/src/main/resources/db/migration/V<n>__<what>.sql`. Never edit an applied one.
- **Tests:** see [AGENT.md](AGENT.md): only for code with cccc cognitive complexity > 5, or containing a regex.

## Branches, CI/CD

Git flow: `develop` integrates, `main` is production, releases are tags. See [CONTRIBUTING.md](CONTRIBUTING.md).

| Event | Workflow | Result |
|---|---|---|
| PR to `develop` / `main` | `ci.yaml` | branch rule check, backend tests, frontend build, actionlint, both images smoke tested |
| push to `develop` | `build.yaml` | `ghcr.io/eflorent2020/alex-{api,web}:develop`, `:sha-<12>` |
| push to `main` | `build.yaml` | `:main`, `:sha-<12>` |
| tag `vX.Y.Z` | `build.yaml` | `:X.Y.Z`, `:X.Y`, `:latest` |
| after deploy, daily | `e2e.yaml` | public checks on https://www.alex-app.fr and https://api.alex-app.fr |
| weekly | `cleanup-ghcr.yaml`, Dependabot (→ `develop`) | registry kept to 20 versions; dependency PRs |

## Deploy

```bash
ssh root@poney.pianoml.org 'bash -s' < deploy/install.sh
```

See [DEPLOY.md](DEPLOY.md).

## License

[AGPL-3.0-only](LICENSE) — GNU Affero General Public License v3, without the "or later" clause.
The API, the website and the Obsidian plugin are under the same license: anyone running a modified
version as a network service must offer its source to the users interacting with it (section 13).
Third-party dependencies keep their own licenses.
