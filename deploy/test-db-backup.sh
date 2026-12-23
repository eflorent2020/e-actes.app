#!/usr/bin/env bash
# Rotation of deploy/db-backup.sh simulated over 400 days (BACKUP-SPEC.md §10.2): after each day's backup and
# rotation, the right files are kept — 7 daily, 4 weekly (Sundays), 12 monthly (1st of the month). Run by CI.
# shellcheck disable=SC2012  # file names here are generated dates
set -euo pipefail
# shellcheck source=deploy/db-backup.sh
. "$(dirname "$0")/db-backup.sh"

bucket=$(mktemp -d)
trap 'rm -rf "$bucket"' EXIT
mkdir -p "$bucket/daily" "$bucket/weekly" "$bucket/monthly"
start=2026-01-01
for i in $(seq 0 399); do
  day=$(date -d "$start + $i days" +%F)
  while read -r key; do touch "$bucket/$key"; done < <(targets "$day")
  for p in daily:7 weekly:4 monthly:12; do
    ls "$bucket/${p%%:*}" | sed "s#^#${p%%:*}/#" | to_prune "${p#*:}" | while read -r old; do rm "$bucket/$old"; done
  done
done
last=$(date -d "$start + 399 days" +%F)

fail() { echo "FAIL: $*" >&2; exit 1; }
[ "$(ls "$bucket/daily" | wc -l)" = 7 ] || fail "daily count"
[ "$(ls "$bucket/weekly" | wc -l)" = 4 ] || fail "weekly count"
[ "$(ls "$bucket/monthly" | wc -l)" = 12 ] || fail "monthly count"
[ -e "$bucket/daily/$last.dump.age" ] || fail "today's daily missing"
[ -e "$bucket/daily/$(date -d "$last - 6 days" +%F).dump.age" ] || fail "7th daily missing"
[ ! -e "$bucket/daily/$(date -d "$last - 7 days" +%F).dump.age" ] || fail "8th daily kept"
[ -e "$bucket/monthly/$(date -d "$last" +%Y-%m).dump.age" ] || fail "this month's monthly missing"
for f in "$bucket"/weekly/*; do
  w=$(basename "$f" .dump.age)
  case "$w" in *-W[0-9][0-9]) ;; *) fail "weekly name $w" ;; esac
done
# the 12 monthly are the 12 most recent firsts of the month
expected=$(for m in $(seq 0 11); do date -d "$(date -d "$last" +%Y-%m-01) - $m months" +%Y-%m; done | sort | tr '\n' ' ')
actual=$(ls "$bucket/monthly" | sed 's/.dump.age//' | sort | tr '\n' ' ')
[ "$expected" = "$actual" ] || fail "monthly: $actual, expected $expected"
echo "rotation over 400 days: 7 daily, 4 weekly, 12 monthly kept"
