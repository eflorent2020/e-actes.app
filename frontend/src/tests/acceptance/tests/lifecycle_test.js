// A subscription's life over time, on Stripe test clocks (Stripe's recommended way to test billing): the months
// pass in minutes, Stripe sends its real webhooks, the site must renew, invoice, convert a trial and fall into
// unpaid. The account is set up through the site's API (the forms are covered by subscribe_test.js).
import assert from 'node:assert/strict';

import { newAccount } from '../support/accounts.js';
import { exec, lit, one, until } from '../support/db.js';
import { api, signUp, siren } from '../support/site.js';
import {
  advance,
  attachCard,
  clockCustomer,
  payTestSubscription,
  setDefaultCard,
} from '../support/stripe.js';

const DAY = 86_400;

Feature('Vie d’un abonnement (horloges de test Stripe)');

/** A tester on a test clock, with an offer's checkout opened (our row INCOMPLETE) and paid on Stripe's API. */
async function subscribed(I, code, trial) {
  const { email, password } = newAccount();
  await signUp(I, email, password);
  const user = one(`SELECT id FROM app_user WHERE email = ${lit(email)}`).id;
  const { clock, customer, now } = await clockCustomer(email);
  // the site uses this customer (on the clock) instead of creating one
  exec(`INSERT INTO payment_customer (user_id, provider, external_id, billing_synced_at)
        VALUES (${lit(user)}, 'STRIPE_TEST', ${lit(customer)}, now());`);
  await api(I, 'PUT', '/account/billing', {
    company: 'Cabinet Horloge',
    address: { line1: '4 rue de la République', postalCode: '69002', city: 'Lyon' },
    siren: siren(),
  });
  const products = await api(I, 'GET', '/account/billing/products');
  const price = products.find((p) => p.product.code === code).product.prices[0].id;
  const started = await api(I, 'POST', '/account/billing/checkout', {
    priceId: price,
    trial,
    termsVersion: '2027-01-01',
  });
  const row = started.subscriptionId;
  const priceRef = one(
    `SELECT external_price_ref_test AS r FROM billing_price WHERE id = ${lit(price)}`,
  ).r;
  const subscription = await payTestSubscription({
    customer,
    priceRef,
    row,
    priceId: price,
    userId: user,
    trialDays: trial ? 30 : 0,
  });
  return { clock, customer, now, row, subscription };
}

const invoices = (row) => `SELECT count(*) AS n FROM invoice WHERE subscription_id = ${lit(row)}`;

Scenario('renouvellement mensuel facturé, puis échéance refusée : impayé', async ({ I }) => {
  const s = await subscribed(I, 'cabinet-byok', false);
  await until(`SELECT 1 FROM billing_subscription WHERE id = ${lit(s.row)} AND status = 'ACTIVE'`);
  assert.equal(one(invoices(s.row)).n, 1);

  // a month later: Stripe renews and charges, the site invoices the new period
  await advance(s.clock, s.now + 31 * DAY + 2 * 3600);
  await until(`${invoices(s.row)} HAVING count(*) >= 2`, { timeoutMs: 120_000 });
  const renewed =
    one(`SELECT status, current_period_end > to_timestamp(${s.now + 31 * DAY}) AS moved
                       FROM billing_subscription WHERE id = ${lit(s.row)}`);
  assert.equal(renewed.status, 'ACTIVE');
  assert.ok(renewed.moved, 'the period moved on');

  // the card now declines: the next renewal fails, the subscription is unpaid, the client told
  await setDefaultCard(
    s.customer,
    s.subscription,
    await attachCard(s.customer, 'pm_card_chargeCustomerFail'),
  );
  await advance(s.clock, s.now + 62 * DAY + 2 * 3600);
  await until(
    `SELECT 1 FROM billing_subscription WHERE id = ${lit(s.row)} AND status = 'PAST_DUE'
               AND grace_until IS NOT NULL`,
    { timeoutMs: 120_000 },
  );
  await until(`SELECT 1 FROM email_outbox o JOIN billing_subscription b ON b.user_id = o.user_id
               WHERE b.id = ${lit(s.row)} AND o.template = 'BILLING_SUBSCRIPTION_PAST_DUE'`);
  assert.equal(one(invoices(s.row)).n, 2, 'no invoice for an unpaid period');
});

Scenario('essai de 30 jours : rien de facturé, puis converti en abonnement payé', async ({ I }) => {
  const s = await subscribed(I, 'cabinet-ia-essentiel', true);
  await until(
    `SELECT 1 FROM billing_subscription WHERE id = ${lit(s.row)} AND status = 'TRIALING'`,
  );
  assert.equal(one(invoices(s.row)).n, 0);

  // the trial runs (at most two intervals per advance), then ends: the first period is charged and invoiced
  await advance(s.clock, s.now + 15 * DAY);
  assert.equal(
    one(`SELECT status FROM billing_subscription WHERE id = ${lit(s.row)}`).status,
    'TRIALING',
  );
  await advance(s.clock, s.now + 30 * DAY + 2 * 3600);
  await until(`SELECT 1 FROM billing_subscription WHERE id = ${lit(s.row)} AND status = 'ACTIVE'`, {
    timeoutMs: 120_000,
  });
  await until(`${invoices(s.row)} HAVING count(*) = 1`);
  await until(`SELECT 1 FROM email_outbox o JOIN billing_subscription b ON b.user_id = o.user_id
               WHERE b.id = ${lit(s.row)} AND o.template = 'BILLING_TRIAL_CONVERTED'`);
});

Scenario(
  'renouvellement demandant une authentification 3-D Secure : le client est prévenu',
  async ({ I }) => {
    const s = await subscribed(I, 'cabinet-byok', false);
    await until(
      `SELECT 1 FROM billing_subscription WHERE id = ${lit(s.row)} AND status = 'ACTIVE'`,
    );

    // the bank now asks for authentication on every payment, off-session renewals included
    await setDefaultCard(
      s.customer,
      s.subscription,
      await attachCard(s.customer, 'pm_card_authenticationRequired'),
    );
    await advance(s.clock, s.now + 31 * DAY + 2 * 3600);
    await until(
      `SELECT 1 FROM payment_event WHERE provider = 'STRIPE_TEST' AND type = 'invoice.payment_action_required'
     AND status = 'PROCESSED' AND payload::text LIKE ${lit(`%${s.subscription}%`)}`,
      { timeoutMs: 120_000 },
    );
    // the client is told, with the link to Stripe's page where the bank authenticates the payment (the mail's
    // parameters are cleared once sent: only its existence is checked)
    await until(`SELECT 1 FROM email_outbox o JOIN billing_subscription b ON b.user_id = o.user_id
               WHERE b.id = ${lit(s.row)} AND o.template = 'BILLING_PAYMENT_ACTION_REQUIRED'`);
    assert.equal(one(invoices(s.row)).n, 1, 'no invoice until the payment is authenticated');
  },
);
