# backend: eactes-api

Spring Boot 4.2 / Java 25, every endpoint under `/api` (`server.servlet.context-path`). Postgres through JDBC +
Flyway, everything in the `eactes` schema (production: mcp's shared instance, see ../DEPLOY.md).

```bash
docker compose up -d db          # from the repository root: local Postgres on 127.0.0.1:5433
./mvnw spring-boot:run           # http://localhost:8080/api/, /api/healthz/readiness
./mvnw verify                    # tests (Testcontainers: needs Docker)
```

Migrations: `src/main/resources/db/migration/V<n>__<what>.sql`, forward only.
