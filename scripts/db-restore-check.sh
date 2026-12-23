#!/usr/bin/env bash
# Restores a database backup (deploy/db-backup.sh, already decrypted) into a throwaway PostgreSQL and checks it
# (plugin's BACKUP-SPEC.md §10.2): tables present and counted, every commit chained to the one before it, every
# mirror's head equal to its last commit. Used by the monthly restore check (.github/workflows/restore-check.yaml)
# and by hand before a real restoration. Connection: the usual PG* variables (a superuser of a database to spoil).
#
#   scripts/db-restore-check.sh db.dump
set -euo pipefail
dump=${1:?usage: db-restore-check.sh <db.dump>}

psql -v ON_ERROR_STOP=1 -qc "DROP SCHEMA IF EXISTS eactes CASCADE" -c "DO \$\$ BEGIN CREATE ROLE eactes; EXCEPTION WHEN duplicate_object THEN NULL; END \$\$"
pg_restore --no-owner --exit-on-error -d "${PGDATABASE:-postgres}" "$dump"

q() { psql -v ON_ERROR_STOP=1 -qAt -c "SET row_security = off" -c "$1"; }
echo "accounts: $(q 'SELECT count(*) FROM eactes.app_user')"
echo "mirrors: $(q 'SELECT count(*) FROM eactes.backup_vault'), files: $(q 'SELECT count(*) FROM eactes.backup_file'), commits: $(q 'SELECT count(*) FROM eactes.backup_commit')"
echo "migrations: $(q 'SELECT max(version::int) FROM eactes.flyway_schema_history WHERE success')"

broken=$(q "SELECT count(*) FROM eactes.backup_commit c JOIN eactes.backup_commit p ON p.user_id = c.user_id AND p.n = c.n - 1
            WHERE c.prev_token IS DISTINCT FROM p.token")
heads=$(q "SELECT count(*) FROM eactes.backup_vault v LEFT JOIN eactes.backup_commit c ON c.user_id = v.user_id AND c.n = v.head_n
           WHERE v.head_n > 0 AND (c.token IS NULL OR c.token IS DISTINCT FROM v.head_token)")
missing=$(q "SELECT count(*) FROM eactes.backup_file f LEFT JOIN eactes.backup_object o ON o.user_id = f.user_id AND o.object_id = f.object_id
             WHERE f.object_id IS NOT NULL AND o.object_id IS NULL")
echo "broken links: $broken, heads not matching their commit: $heads, files without their object row: $missing"
if [ "$broken" != 0 ] || [ "$heads" != 0 ] || [ "$missing" != 0 ]; then
    echo "FAIL: the restored database is not consistent" >&2
    exit 1
fi
echo "restore check: ok"
