# backend: eactes-api

Spring Boot 4.2 / Java 25, every endpoint under `/api` (`server.servlet.context-path`). Postgres through JDBC +
Flyway, everything in the `eactes` schema (production: mcp's shared instance, see ../DEPLOY.md).

```bash
docker compose up -d db          # from the repository root: local Postgres on 127.0.0.1:5433
./mvnw spring-boot:run           # http://localhost:8080/api/, /api/healthz/readiness
./mvnw verify                    # tests (Testcontainers: needs Docker)
```

Migrations: `src/main/resources/db/migration/V<n>__<what>.sql`, forward only.

| Package | What |
|---|---|
| `account` | sign-up, email confirmation, login (Argon2id, lockout), lost password, deletion, admin roles |
| `security` | session cookie `__Host-eactes_session` (HttpOnly, hashed in DB), CSRF (`XSRF-TOKEN` / `X-XSRF-TOKEN`) |
| `oauth` | desktop app: authorization code + PKCE + DPoP, ES256 access tokens, in-memory rotating keys, JWKS |
| `mail` | transactional outbox, sent through Resend (`log` mode locally) |
| `maintenance` | daily retention job |

Contract: `src/main/resources/static/openapi.yaml` (Swagger UI at `/api/swagger-ui.html`).
