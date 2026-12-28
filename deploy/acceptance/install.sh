#!/usr/bin/env bash
# Database access of the acceptance tests (frontend/src/tests/acceptance/README.md), ON THE HOST, as root:
#   ssh root@poney.pianoml.org 'bash -s' < deploy/acceptance/install.sh "ssh-ed25519 AAAA… alex-acceptance"
# Installs /usr/local/sbin/alex-acceptance-sql (SQL on stdin, role `alex`, schema alex only) and, with a public key,
# authorises that key for this command only (no shell, no forwarding, no terminal). Idempotent.
set -euo pipefail
RAW=https://raw.githubusercontent.com/eflorent2020/e-actes.app/${ALEX_REF:-main}
curl -fsSL "$RAW/deploy/acceptance/alex-acceptance-sql" -o /usr/local/sbin/alex-acceptance-sql
chmod 755 /usr/local/sbin/alex-acceptance-sql
echo "installed /usr/local/sbin/alex-acceptance-sql"
key=${1:-}
if [ -n "$key" ]; then
    line="command=\"/usr/local/sbin/alex-acceptance-sql\",no-pty,no-port-forwarding,no-agent-forwarding,no-X11-forwarding $key"
    touch /root/.ssh/authorized_keys
    grep -qF "$key" /root/.ssh/authorized_keys || { echo "$line" >> /root/.ssh/authorized_keys; echo "key authorised (forced command)"; }
fi
