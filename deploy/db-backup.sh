#!/usr/bin/env bash
# Daily encrypted backup of the database to S3, with a standard rotation (plugin's BACKUP-SPEC.md §10.2). Installed
# by deploy/install.sh as /usr/local/sbin/eactes-db-backup, run by eactes-db-backup.timer at 3:00 (Paris time).
#
#   systemctl start eactes-db-backup.service        # back up now
#   journalctl -u eactes-db-backup.service           # last runs
#
# What it does, failing loudly at the first error (nothing is pruned unless the new backup is safely stored):
#   1. pg_dump -Fc of our schema (`eactes`: accounts, OAuth, backup journal, keyrings), one consistent snapshot,
#      checked readable (pg_restore --list);
#   2. encrypted with age for the backup public key (the private key is NOT on this host);
#   3. sent to the dedicated bucket with its own credentials, the SHA-256 checked by S3 on receipt, then the stored
#      size read back;
#   4. daily/AAAA-MM-JJ, plus weekly/AAAA-Wss on Sundays and monthly/AAAA-MM on the 1st (server-side copies);
#   5. rotation: 7 daily, 4 weekly, 12 monthly kept, older ones deleted (a 400-day lifecycle rule on the bucket is
#      the safety net);
#   6. heartbeat in eactes.ops_job: the API alerts the admins if there is no backup of the day at 6:00.
#
# Configuration: /opt/alex/app/db-backup.env (chmod 600), see DEPLOY.md « Database backup ».
set -euo pipefail

ENV_FILE=${ALEX_DB_BACKUP_ENV:-/opt/alex/app/db-backup.env}
AWS_IMAGE=${ALEX_AWS_IMAGE:-amazon/aws-cli:2.27.50}
KEEP_DAILY=7
KEEP_WEEKLY=4
KEEP_MONTHLY=12

log() { printf '%s %s\n' "$(date -u +%FT%TZ)" "$*"; }
die() { log "ERROR: $*" >&2; exit 1; }

# Keys of a prefix to delete so that only the `keep` most recent remain. Keys embed their date (AAAA-MM-JJ,
# AAAA-Wss, AAAA-MM): lexicographic order is chronological. Reads keys on stdin, one per line.
to_prune() {
  local keep=$1
  sort | head -n "-$keep"
}

# Where today's backup goes: daily always, weekly on Sundays, monthly on the 1st. Args: date (AAAA-MM-JJ).
targets() {
  local day=$1
  printf 'daily/%s.dump.age\n' "$day"
  [ "$(date -d "$day" +%u)" = 7 ] && printf 'weekly/%s.dump.age\n' "$(date -d "$day" +%G-W%V)"
  [ "$(date -d "$day" +%d)" = 01 ] && printf 'monthly/%s.dump.age\n' "$(date -d "$day" +%Y-%m)"
  return 0
}

s3() {
  docker run --rm -i --network host -e AWS_ACCESS_KEY_ID="$ALEX_DB_BACKUP_S3_ACCESS_KEY" -e AWS_SECRET_ACCESS_KEY="$ALEX_DB_BACKUP_S3_SECRET_KEY" \
    -e AWS_DEFAULT_REGION="${ALEX_DB_BACKUP_S3_REGION:-garage}" -v "$WORK:/work" -w /work "$AWS_IMAGE" \
    --endpoint-url "$ALEX_DB_BACKUP_S3_ENDPOINT" "$@"
}

heartbeat() {
  docker exec -i "$DB_CONTAINER" psql -v ON_ERROR_STOP=1 -qAt -U "$DB_ADMIN" -d "$DB_NAME" -c \
    "INSERT INTO eactes.ops_job (job, finished_at, detail) VALUES ('db-backup', now(), '$1'::jsonb)
     ON CONFLICT (job) DO UPDATE SET finished_at = now(), detail = EXCLUDED.detail" >/dev/null
}

main() {
  [ -r "$ENV_FILE" ] || die "missing $ENV_FILE"
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  : "${ALEX_DB_BACKUP_S3_ENDPOINT:?}" "${ALEX_DB_BACKUP_S3_BUCKET:?}" "${ALEX_DB_BACKUP_S3_ACCESS_KEY:?}"
  : "${ALEX_DB_BACKUP_S3_SECRET_KEY:?}" "${ALEX_DB_BACKUP_AGE_RECIPIENT:?}"
  DB_CONTAINER=${ALEX_DB_CONTAINER:-alex_mcp-db-1}   # docker exec needs the container name, not the network alias
  DB_NAME=${ALEX_DB_NAME:-legi}
  DB_ADMIN=${LEGI_DB_ADMIN:-legi}
  command -v age >/dev/null || die "age is not installed (apt install age)"
  exec 9>"${ALEX_DB_BACKUP_LOCK:-/run/lock/eactes-db-backup.lock}"
  flock -n 9 || die "another backup is running"

  WORK=$(mktemp -d /var/tmp/eactes-db-backup.XXXXXX)
  trap 'rm -rf "$WORK"' EXIT
  local day bucket first key size sha stored
  day=$(TZ=Europe/Paris date +%F)
  bucket=$ALEX_DB_BACKUP_S3_BUCKET

  log "dump of schema eactes"
  docker exec "$DB_CONTAINER" pg_dump -U "$DB_ADMIN" -d "$DB_NAME" -n eactes -Fc >"$WORK/db.dump"
  docker exec -i "$DB_CONTAINER" pg_restore --list <"$WORK/db.dump" >/dev/null || die "the dump is not readable"
  age -r "$ALEX_DB_BACKUP_AGE_RECIPIENT" -o "$WORK/db.dump.age" "$WORK/db.dump"
  rm -f "$WORK/db.dump"
  size=$(stat -c %s "$WORK/db.dump.age")
  sha=$(openssl dgst -sha256 -binary "$WORK/db.dump.age" | base64)

  first=""
  while read -r key; do
    if [ -z "$first" ]; then
      log "upload s3://$bucket/$key ($size bytes)"
      s3 s3api put-object --bucket "$bucket" --key "$key" --body db.dump.age --checksum-algorithm SHA256 \
        --checksum-sha256 "$sha" >/dev/null
      first=$key
    else
      log "copy to $key"
      s3 s3api copy-object --bucket "$bucket" --copy-source "$bucket/$first" --key "$key" >/dev/null
    fi
    stored=$(s3 s3api head-object --bucket "$bucket" --key "$key" --query ContentLength --output text)
    [ "$stored" = "$size" ] || die "$key: stored size $stored, expected $size"
  done < <(targets "$day")

  local prefix keep old
  for prefix in daily:$KEEP_DAILY weekly:$KEEP_WEEKLY monthly:$KEEP_MONTHLY; do
    keep=${prefix#*:}
    prefix=${prefix%%:*}
    s3 s3api list-objects-v2 --bucket "$bucket" --prefix "$prefix/" --query 'Contents[].Key' --output text \
      | tr '\t' '\n' | sed -e '/^None$/d' -e '/^$/d' | to_prune "$keep" | while read -r old; do
        log "rotation: delete $old"
        s3 s3api delete-object --bucket "$bucket" --key "$old" >/dev/null
      done
  done

  heartbeat "{\"key\":\"$first\",\"bytes\":$size}"
  log "done: $first"
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  main "$@"
fi
