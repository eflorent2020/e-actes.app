// The acceptance tests' accounts: created by the tests, all named acceptance+…@ACCEPTANCE_EMAIL_DOMAIN, and
// removed with everything they left (base and Stripe test account) by `cleanup`, run before and after each run,
// failed or not: the base is back to its initial state and the test can be replayed.
import { randomBytes } from 'node:crypto';

import { exec, lit, rows } from './db.js';
import { deleteClocks, deleteCustomer, expireOpenCheckouts, paymentIds } from './stripe.js';

const DOMAIN = process.env.ACCEPTANCE_EMAIL_DOMAIN ?? 'alex-app.fr';
const PATTERN = `acceptance+%@${DOMAIN}`;

export function newAccount() {
  const id = `${Date.now().toString(36)}${randomBytes(3).toString('hex')}`;
  return {
    email: `acceptance+${id}@${DOMAIN}`,
    password: `Acc-${randomBytes(12).toString('base64url')}`,
  };
}

/** A billing tester (MODOP-Stripe.md): pays on the Stripe test channel, never for real. */
export function makeTester(email) {
  exec(`UPDATE app_user SET roles = array_append(roles, 'BILLING_TESTER')
        WHERE email = ${lit(email)} AND NOT 'BILLING_TESTER' = ANY (roles);`);
}

/** Everything the acceptance accounts left, here and in the Stripe test account. Idempotent. */
export async function cleanup() {
  const users = `SELECT id FROM app_user WHERE email LIKE ${lit(PATTERN)}`;
  const customers = rows(`SELECT external_id FROM payment_customer
                          WHERE provider = 'STRIPE_TEST' AND user_id IN (${users})`);
  const payments = [];
  for (const c of customers) payments.push(...(await paymentIds(c.external_id)));
  // open payment pages closed first: left open, they expire 24 h later for deleted orders (alert e-mails)
  for (const c of customers) await expireOpenCheckouts(c.external_id);
  for (const c of customers) await deleteCustomer(c.external_id);
  await deleteClocks();
  const paid = payments.map((p) => ` UNION SELECT ${lit(p)}`).join('');
  // one transaction (the forced command): ids kept first, the user's deletion cascades the rest
  exec(`
    CREATE TEMP TABLE acc_user ON COMMIT DROP AS ${users};
    CREATE TEMP TABLE acc_order ON COMMIT DROP AS
      SELECT id FROM billing_order WHERE user_id IN (SELECT id FROM acc_user);
    CREATE TEMP TABLE acc_sub ON COMMIT DROP AS
      SELECT id, external_id FROM billing_subscription WHERE user_id IN (SELECT id FROM acc_user);
    CREATE TEMP TABLE acc_cus ON COMMIT DROP AS
      SELECT external_id FROM payment_customer WHERE user_id IN (SELECT id FROM acc_user);
    -- a live invoice is never deleted (trigger): an acceptance account that paid for real stops everything here
    DELETE FROM invoice WHERE user_id IN (SELECT id FROM acc_user) AND corrects_invoice_id IS NOT NULL;
    DELETE FROM invoice WHERE user_id IN (SELECT id FROM acc_user);
    DELETE FROM trial_usage WHERE user_id IN (SELECT id FROM acc_user) OR subscription_id IN (SELECT id FROM acc_sub);
    DELETE FROM payment_event WHERE provider LIKE '%\\_TEST' AND EXISTS (
      SELECT 1 FROM (SELECT id::text AS v FROM acc_order UNION SELECT id::text FROM acc_sub
                     UNION SELECT external_id FROM acc_sub WHERE external_id IS NOT NULL
                     UNION SELECT external_id FROM acc_cus${paid}) x
      WHERE payment_event.payload::text LIKE '%' || x.v || '%');
    DELETE FROM entitlement WHERE user_id IN (SELECT id FROM acc_user);
    DELETE FROM email_outbox WHERE recipient LIKE ${lit(PATTERN)};
    DELETE FROM app_user WHERE id IN (SELECT id FROM acc_user);
    DELETE FROM billing_order WHERE id IN (SELECT id FROM acc_order);
    DELETE FROM billing_subscription WHERE id IN (SELECT id FROM acc_sub);
    -- the test numbering starts again when no test invoice is left
    DELETE FROM invoice_sequence WHERE series IN ('TF', 'TAV') AND NOT EXISTS (SELECT 1 FROM invoice WHERE NOT livemode);`);
}
