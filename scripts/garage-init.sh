#!/usr/bin/env bash
# Initialises the local Garage of docker compose (profile localdb) once: layout, the API's and the erasing task's
# keys, the bucket eactes-backup-dev. Prints the secrets to put in .env (EACTES_BACKUP_S3_SECRET_KEY,
# EACTES_BACKUP_S3_GC_SECRET_KEY). Local development only.
set -euo pipefail
g() { docker compose exec -T garage /garage "$@" 2>/dev/null; }
for _ in $(seq 50); do
  node=$(g status 2>/dev/null | awk '/NO ROLE ASSIGNED/ {print $1; exit}') || true
  if [ -n "${node:-}" ] || g layout show 2>/dev/null | grep -q "dc1"; then break; fi
  sleep 0.2
done
if [ -n "${node:-}" ]; then
  g layout assign -z dc1 -c 1G "$node" >/dev/null
  g layout apply --version 1 >/dev/null
fi
api_secret=$(openssl rand -hex 32)
gc_secret=$(openssl rand -hex 32)
g key import --yes -n eactes-api GK000000000000000000000de1 "$api_secret" >/dev/null
g key import --yes -n eactes-gc GK000000000000000000000de2 "$gc_secret" >/dev/null
g bucket create eactes-backup-dev >/dev/null 2>&1 || true
g bucket allow --read --write eactes-backup-dev --key GK000000000000000000000de1 >/dev/null
g bucket allow --read --write eactes-backup-dev --key GK000000000000000000000de2 >/dev/null
echo "Add to .env, then: docker compose up -d api"
echo "EACTES_BACKUP_S3_SECRET_KEY=$api_secret"
echo "EACTES_BACKUP_S3_GC_SECRET_KEY=$gc_secret"
