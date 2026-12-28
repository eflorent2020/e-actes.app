#!/usr/bin/env bash
# Install or update www.alex-app.fr ON THE HOST, behind its shared edge Caddy (DEPLOY.md). As root, e.g.:
#   ssh root@poney.pianoml.org 'bash -s' < deploy/install.sh                          # follow :main
#   ssh root@poney.pianoml.org 'ALEX_IMAGE_TAG=1.0.0 bash -s' < deploy/install.sh   # pin a release
# Idempotent. Steps (each one checks before it changes anything):
#   1. prerequisites: the edge Caddyfile imports sites/*.caddy, edge network + Caddy container exist, DNS
#      (www + api) points here, mcp.alex-app.fr's Postgres (alex_mcp-db-1) runs and its network exists
#   2. compose files + Caddy site fetched from GitHub (ALEX_REF); .env created once (generated password,
#      chmod 600), on updates only the image lines are rewritten
#   3. database: role `alex` + schema `alex` on mcp's instance (created once, password kept in sync)
#   4. docker compose pull + up (never builds on the host), wait until every service is healthy
#   5. Caddy site installed, `caddy validate` BEFORE `caddy reload` (the edge serves other sites: on a
#      validation failure our file is reverted and nothing is reloaded)
#   6. public checks over HTTPS
#   7. autodeploy: /usr/local/sbin/alex-app-autodeploy + its timer, enabled once the checks above have passed
#   8. database backup: /usr/local/sbin/alex-db-backup + its daily timer, enabled once db-backup.env exists
set -euo pipefail

REPO=${ALEX_REPO:-eflorent2020/e-actes.app}
REF=${ALEX_REF:-main}                           # git ref for the compose files + Caddy site
IMAGE_TAG=${ALEX_IMAGE_TAG:-main}               # :main = latest release merged to main; pin X.Y.Z
DIR=${ALEX_DIR:-/opt/alex/alex_app}
DOMAIN=${ALEX_DOMAIN:-www.alex-app.fr}           # the site (+ /api, same origin)
API_DOMAIN=${ALEX_API_DOMAIN:-api.alex-app.fr}   # the public API host (/x -> /api/x)
CADDY_DIR=${CADDY_DIR:-/opt/pianoml/edge/caddy}
CADDY_CONTAINER=${CADDY_CONTAINER:-pianoml-edge-caddy-1}
EDGE_NETWORK=${EDGE_NETWORK:-pianoml-edge}
# mcp.alex-app.fr's Postgres (/opt/alex/alex_mcp, Compose project `alex_mcp`; network `legi_default` and alias `legi-db-1` kept for us): we own only the `alex` schema in it.
DB_CONTAINER=${ALEX_DB_CONTAINER:-alex_mcp-db-1}     # docker exec: the real container name
DB_HOST=${ALEX_DB_HOST:-legi-db-1}                   # JDBC host: its alias on legi_default (kept by mcp for us)
DB_NETWORK=${ALEX_DB_NETWORK:-legi_default}
DB_NAME=${ALEX_DB_NAME:-legi}
DB_ADMIN=${LEGI_DB_ADMIN:-legi}                   # the instance's superuser (POSTGRES_USER of mcp's stack)

log() { printf '\n== %s\n' "$*"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
[ "$(id -u)" = 0 ] || die "run as root"
OWNER=${REPO%%/*}
API_IMAGE="ghcr.io/${OWNER,,}/alex-api:${IMAGE_TAG}"
WEB_IMAGE="ghcr.io/${OWNER,,}/alex-web:${IMAGE_TAG}"
RAW="https://raw.githubusercontent.com/${REPO}/${REF}"

log "1. prerequisites"
grep -q '^[[:space:]]*import sites/\*\.caddy' "$CADDY_DIR/Caddyfile" \
    || die "$CADDY_DIR/Caddyfile does not import sites/*.caddy"
docker network inspect "$EDGE_NETWORK" >/dev/null 2>&1 || die "docker network $EDGE_NETWORK missing"
[ "$(docker inspect -f '{{.State.Running}}' "$CADDY_CONTAINER" 2>/dev/null)" = true ] \
    || die "Caddy container $CADDY_CONTAINER is not running"
for domain in "$DOMAIN" "$API_DOMAIN"; do
    resolved=$(getent ahostsv4 "$domain" | awk 'NR==1 {print $1}')
    [ -n "$resolved" ] || die "$domain does not resolve (create the A record first: Let's Encrypt rate limits)"
    grep -qx "$resolved" < <(hostname -I | tr ' ' '\n') || die "$domain resolves to $resolved, not this host"
done
[ "$(docker inspect -f '{{.State.Running}}' "$DB_CONTAINER" 2>/dev/null)" = true ] \
    || die "Postgres container $DB_CONTAINER (mcp.alex-app.fr, /opt/alex/alex_mcp) is not running"
docker network inspect "$DB_NETWORK" >/dev/null 2>&1 || die "docker network $DB_NETWORK (mcp's stack) missing"
echo "ok"

log "2. files in $DIR (ref $REF)"
install -d -m 0755 "$DIR" "$DIR/deploy/caddy"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for file in docker-compose.yml docker-compose.prod.yml deploy/caddy/www.caddy \
        deploy/autodeploy.sh deploy/systemd/alex-app-autodeploy.service deploy/systemd/alex-app-autodeploy.timer \
        deploy/db-backup.sh deploy/systemd/alex-db-backup.service deploy/systemd/alex-db-backup.timer; do
    curl -fsSL "$RAW/$file" -o "$tmp/$(basename "$file")" || die "cannot fetch $RAW/$file"
done
install -m 0644 "$tmp/docker-compose.yml" "$tmp/docker-compose.prod.yml" "$DIR/"
install -m 0644 "$tmp/www.caddy" "$DIR/deploy/caddy/www.caddy"
install -d -m 0755 "$DIR/deploy/systemd"
install -m 0755 "$tmp/autodeploy.sh" "$DIR/deploy/autodeploy.sh"
install -m 0644 "$tmp/alex-app-autodeploy.service" "$tmp/alex-app-autodeploy.timer" "$DIR/deploy/systemd/"
install -m 0755 "$tmp/db-backup.sh" "$DIR/deploy/db-backup.sh"
install -m 0644 "$tmp/alex-db-backup.service" "$tmp/alex-db-backup.timer" "$DIR/deploy/systemd/"
cd "$DIR"

set_env() {  # key value: rewrite or append one .env line
    if grep -q "^$1=" .env; then sed -i "s|^$1=.*|$1=$2|" .env; else echo "$1=$2" >> .env; fi
}
if [ ! -f .env ]; then
    umask 077
    cat > .env <<ENV
# Created by deploy/install.sh on $(date -u +%Y-%m-%dT%H:%M:%SZ). Reference: .env.example
COMPOSE_PROJECT_NAME=alex
COMPOSE_FILE=docker-compose.yml:docker-compose.prod.yml
EDGE_NETWORK=$EDGE_NETWORK
ALEX_DB_NETWORK=$DB_NETWORK
ALEX_DB_HOST=$DB_HOST
ALEX_DB_NAME=$DB_NAME
ALEX_DB_PASSWORD=$(openssl rand -hex 24)
# Low traffic; the host (12 cores / 31 GB) is shared with PianoML, the OCR API and mcp.
API_MEM_LIMIT=512m
API_CPUS=1
ENV
    umask 022
    echo "created .env (database password generated)"
else
    echo "kept existing .env"
fi
# Compose project `alex`: an existing stack under another name is stopped and removed first (its containers would
# otherwise keep the same edge aliases next to the new ones); the external networks and the data are untouched.
project=$(sed -n 's/^COMPOSE_PROJECT_NAME=//p' .env)
if [ -n "$project" ] && [ "$project" != alex ]; then
    docker compose -p "$project" down --remove-orphans </dev/null || true
    set_env COMPOSE_PROJECT_NAME alex
    echo "compose project $project -> alex (old containers removed)"
fi
set_env ALEX_API_IMAGE "$API_IMAGE"
set_env ALEX_WEB_IMAGE "$WEB_IMAGE"
set_env ALEX_VERSION "$IMAGE_TAG"
# Resend (transactional emails), when passed in install.sh's environment; .env keeps it afterwards (never in the
# repository). Without it emails wait in the outbox (ALEX_MAIL_MODE=disabled) and leave once it is set.
if [ -n "${RESEND_API_KEY:-}" ]; then
    set_env RESEND_API_KEY "$RESEND_API_KEY"
    set_env ALEX_MAIL_MODE resend
fi
grep -q '^ALEX_MAIL_MODE=' .env || set_env ALEX_MAIL_MODE disabled
# Admins' second factor: the key that encrypts their TOTP secrets, generated once (CONCEPTION-admin-otp.md).
grep -q '^ALEX_OTP_MASTER_KEY=' .env || set_env ALEX_OTP_MASTER_KEY "$(openssl rand -base64 32)"
# Model router: the key that encrypts the providers' API keys, generated once (CONCEPTION-model-router.md §5.3).
grep -q '^ALEX_LLM_MASTER_KEY=' .env || set_env ALEX_LLM_MASTER_KEY "$(openssl rand -base64 32)"
# Billing: the key that encrypts the e-invoicing platform's credentials, generated once (CONCEPTION-facturation.md §F13).
grep -q '^ALEX_BILLING_MASTER_KEY=' .env || set_env ALEX_BILLING_MASTER_KEY "$(openssl rand -base64 32)"
# 384m (first installs) is too tight since accounts landed: Argon2id takes 19 MiB per concurrent hash.
if [ "$(sed -n 's/^API_MEM_LIMIT=//p' .env)" = 384m ]; then set_env API_MEM_LIMIT 512m; fi
chmod 600 .env
DB_PASSWORD=$(sed -n 's/^ALEX_DB_PASSWORD=//p' .env)
[[ "$DB_PASSWORD" =~ ^[0-9a-f]{16,}$ ]] || die "ALEX_DB_PASSWORD in $DIR/.env must be hex (openssl rand -hex 24)"

# </dev/null (or a heredoc) on every docker call: when this script is piped in (`ssh ... 'bash -s' <
# install.sh`), stdin IS the script, and a docker command would swallow the rest of it.
log "3. role + schema alex on $DB_CONTAINER/$DB_NAME"
# The password goes through stdin (never on a command line). Idempotent: creates once, then only re-syncs
# the password with .env. The role gets no grant on anything else in the database (mcp's tables in public).
docker exec -i "$DB_CONTAINER" psql -q -v ON_ERROR_STOP=1 -U "$DB_ADMIN" -d "$DB_NAME" <<SQL
SELECT 'CREATE ROLE alex LOGIN' WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'alex')\gexec
ALTER ROLE alex WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE CONNECTION LIMIT 10 PASSWORD '$DB_PASSWORD';
CREATE SCHEMA IF NOT EXISTS alex AUTHORIZATION alex;
ALTER ROLE alex IN DATABASE $DB_NAME SET search_path = alex;
SQL
echo "ok: role alex, schema alex"

log "4. pull + up ($API_IMAGE, $WEB_IMAGE)"
docker compose pull --quiet </dev/null
docker compose up -d --no-build --remove-orphans </dev/null
echo -n "waiting for healthy services"
for _ in $(seq 60); do
    unhealthy=$(docker compose ps --format '{{.Service}} {{.Health}}' </dev/null | awk '$2 != "healthy"')
    [ -z "$unhealthy" ] && break
    echo -n .; sleep 3
done
echo
docker compose ps </dev/null
[ -z "$unhealthy" ] || { docker compose logs --tail 30 </dev/null; die "not healthy: $unhealthy"; }
docker compose exec -T api curl -fsS http://127.0.0.1:8080/api/healthz/readiness </dev/null && echo

log "5. Caddy site"
site="$CADDY_DIR/sites/www.caddy"
previous=""
if [ -f "$site" ]; then previous=$(cat "$site"); fi
if [ "$previous" = "$(cat deploy/caddy/www.caddy)" ]; then
    echo "site file unchanged: no reload"
else
    install -m 0644 deploy/caddy/www.caddy "$site"
    if docker exec "$CADDY_CONTAINER" caddy validate --config /etc/caddy/Caddyfile </dev/null >/dev/null 2>&1; then
        docker exec "$CADDY_CONTAINER" caddy reload --config /etc/caddy/Caddyfile </dev/null
        echo "validated + reloaded"
    else
        if [ -n "$previous" ]; then printf '%s\n' "$previous" > "$site"; else rm -f "$site"; fi
        docker exec "$CADDY_CONTAINER" caddy validate --config /etc/caddy/Caddyfile </dev/null || true
        die "caddy validate failed: our site file was reverted, nothing reloaded"
    fi
fi

log "6. public checks"
for _ in $(seq 30); do
    curl -fsS "https://$DOMAIN/api/healthz" >/dev/null 2>&1 \
        && curl -fsS "https://$API_DOMAIN/healthz" >/dev/null 2>&1 && break
    sleep 2  # first load: Let's Encrypt issuance
done
curl -fsS "https://$API_DOMAIN/healthz/readiness" && echo
curl -fsS "https://$API_DOMAIN/" && echo
curl -fsS "https://$DOMAIN/api/healthz/readiness" && echo
site=$(curl -s -o /dev/null -w '%{http_code}' "https://$DOMAIN/")
[ "$site" = 200 ] || die "site: $site (expected 200)"
echo "site: 200"
grep -q '"kty":"EC"' <<< "$(curl -fsS "https://$API_DOMAIN/.well-known/jwks.json")" && echo "jwks: ok"
grep '^ALEX_MAIL_MODE=' .env

log "7. autodeploy (systemd)"
install -m 0755 "$DIR/deploy/autodeploy.sh" /usr/local/sbin/alex-app-autodeploy
if ! cmp -s "$DIR/deploy/systemd/alex-app-autodeploy.service" /etc/systemd/system/alex-app-autodeploy.service \
        || ! cmp -s "$DIR/deploy/systemd/alex-app-autodeploy.timer" /etc/systemd/system/alex-app-autodeploy.timer; then
    install -m 0644 "$DIR/deploy/systemd/alex-app-autodeploy.service" "$DIR/deploy/systemd/alex-app-autodeploy.timer" \
        /etc/systemd/system/
    systemctl daemon-reload
    echo "units installed"
fi
systemctl enable --now alex-app-autodeploy.timer
if grep -qE '^ALEX_(API|WEB)_IMAGE=.*:[0-9]' .env; then
    echo "note: .env pins a version, so the timer will find nothing new. To follow releases:"
    echo "      set the image lines to :main (the default of this script) and run it again."
else
    echo "following: $(grep -m1 '^ALEX_API_IMAGE=' .env)"
fi
log "8. database backup (systemd)"
install -m 0755 "$DIR/deploy/db-backup.sh" /usr/local/sbin/alex-db-backup
if ! cmp -s "$DIR/deploy/systemd/alex-db-backup.service" /etc/systemd/system/alex-db-backup.service \
        || ! cmp -s "$DIR/deploy/systemd/alex-db-backup.timer" /etc/systemd/system/alex-db-backup.timer; then
    install -m 0644 "$DIR/deploy/systemd/alex-db-backup.service" "$DIR/deploy/systemd/alex-db-backup.timer" \
        /etc/systemd/system/
    systemctl daemon-reload
fi
if [ -r "$DIR/db-backup.env" ] && command -v age >/dev/null; then
    systemctl enable --now alex-db-backup.timer
    echo "db backup: timer enabled ($(systemctl show -p NextElapseUSecRealtime --value alex-db-backup.timer))"
else
    echo "WARNING: database backup NOT enabled: create $DIR/db-backup.env (chmod 600, DEPLOY.md « Database backup »)"
    echo "         and install age (apt install age), then run this script again."
fi

cat <<EOF

Deployed $API_IMAGE + $WEB_IMAGE: https://$DOMAIN  https://$API_DOMAIN
Next, from a workstation with the GitHub CLI:
  gh workflow run e2e.yaml --repo $REPO && gh run watch --repo $REPO
EOF
