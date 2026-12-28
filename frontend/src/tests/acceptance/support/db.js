// Direct access to the production database, for the setup and teardown of the acceptance tests (README.md):
// SQL sent over SSH to a forced command of the server (deploy/acceptance/alex-acceptance-sql), run as the role
// `alex` (its schema only), one transaction per call. Values are quoted here: only the tests' own data go in.
import { execFileSync } from 'node:child_process';
import { createHash, randomBytes } from 'node:crypto';

const SSH = process.env.ACCEPTANCE_DB_SSH; // e.g. root@poney.pianoml.org
const COMMAND = process.env.ACCEPTANCE_DB_COMMAND ?? '/usr/local/sbin/alex-acceptance-sql';

/** A SQL literal. */
export function lit(value) {
  if (value === null || value === undefined) return 'NULL';
  return `'${String(value).replaceAll("'", "''")}'`;
}

/** Runs statements (one transaction); returns psql's raw output. */
export function exec(sql) {
  if (!SSH) throw new Error('ACCEPTANCE_DB_SSH is not set (see src/tests/acceptance/README.md)');
  const args = ['-o', 'BatchMode=yes', '-o', 'ConnectTimeout=20'];
  if (process.env.ACCEPTANCE_SSH_KEY_FILE) args.push('-i', process.env.ACCEPTANCE_SSH_KEY_FILE);
  return execFileSync('ssh', [...args, SSH, COMMAND], { input: sql, encoding: 'utf8' }).trim();
}

/** The rows of one query, as objects. */
export function rows(query) {
  const out = exec(`SELECT coalesce(json_agg(t), '[]') FROM (${query}) t;`);
  return JSON.parse(out || '[]');
}

export function one(query) {
  const [row] = rows(query);
  return row;
}

/**
 * A single-use link as the server sends it by email (`/compte/confirmer?token=…`): the token is drawn here and only
 * its SHA-256 goes in `user_token`, as the server does (Tokens.hash), so the real confirmation page consumes it.
 */
export function emailToken(email, purpose = 'VERIFY_EMAIL') {
  const token = randomBytes(32).toString('base64url');
  const hash = createHash('sha256').update(token, 'ascii').digest('hex');
  exec(`
    INSERT INTO user_token (user_id, purpose, token_hash, expires_at)
    SELECT id, ${lit(purpose)}, decode(${lit(hash)}, 'hex'), now() + interval '1 hour'
    FROM app_user WHERE email = ${lit(email)};`);
  return token;
}

/** Waits until `query` returns a row (the server works on the provider's webhooks). */
export async function until(query, { timeoutMs = 60_000, everyMs = 2_000 } = {}) {
  const end = Date.now() + timeoutMs;
  for (;;) {
    const row = one(query);
    if (row) return row;
    if (Date.now() > end) throw new Error(`timed out waiting for: ${query}`);
    await new Promise((r) => setTimeout(r, everyMs));
  }
}
