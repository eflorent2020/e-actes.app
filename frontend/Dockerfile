# syntax=docker/dockerfile:1
# eactes-web: the AnalogJS site, pre-rendered to static HTML, served by Caddy.
# Build: docker build -t eactes-web frontend/
# Output: dist/analog/public (one pre-rendered page per folder, /404/index.html, sitemap.xml).
FROM node:24.24.0-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN --mount=type=cache,target=/root/.npm npm run build \
 && test -f dist/analog/public/index.html && test -f dist/analog/public/404/index.html

FROM caddy:2.11.9-alpine
COPY Caddyfile /etc/caddy/Caddyfile
COPY auth.caddy /etc/caddy/auth.caddy
COPY --from=build /src/dist/analog/public /srv
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --retries=3 CMD wget -qO- http://127.0.0.1:8080/healthz || exit 1
