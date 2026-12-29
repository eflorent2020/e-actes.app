// A refund initiated by an administrator (CONCEPTION-facturation.md §F15), on the Stripe test channel: the admin
// API with its second factor and step-up, Stripe's refund, its webhook, the order and the client told. Partial
// first, then the rest.
import assert from 'node:assert/strict';

import { becomeAdmin, stepUp } from '../support/admin.js';
import { newAccount } from '../support/accounts.js';
import { exec, lit, one, until } from '../support/db.js';
import { api, signUp, siren } from '../support/site.js';
import { payOrder, payTestSubscription, stripe } from '../support/stripe.js';

Feature('Remboursement par un administrateur (canal de test Stripe)');

Scenario('remboursement partiel puis total d’un achat de crédits IA', async ({ I }) => {
  const { email, password } = newAccount();
  await signUp(I, email, password);
  const user = one(`SELECT id FROM app_user WHERE email = ${lit(email)}`).id;
  await api(I, 'PUT', '/account/billing', {
    company: 'Cabinet Remboursement',
    address: { line1: '4 rue de la République', postalCode: '69002', city: 'Lyon' },
    siren: siren(),
  });
  const products = await api(I, 'GET', '/account/billing/products');
  const priceOf = (code) => products.find((p) => p.product.code === code).product.prices[0].id;

  // AI credits are for an account with an AI plan: subscribed first (as lifecycle_test.js does)
  const plan = priceOf('cabinet-ia-essentiel');
  const started = await api(I, 'POST', '/account/billing/checkout', {
    priceId: plan,
    trial: false,
    termsVersion: '2027-01-01',
  });
  const ids = one(`SELECT c.external_id AS customer, p.external_price_ref_test AS ref
                   FROM payment_customer c, billing_price p
                   WHERE c.user_id = ${lit(user)} AND c.provider = 'STRIPE_TEST' AND p.id = ${lit(plan)}`);
  await payTestSubscription({
    customer: ids.customer,
    priceRef: ids.ref,
    row: started.subscriptionId,
    priceId: plan,
    userId: user,
  });
  await until(`SELECT 1 FROM billing_subscription WHERE id = ${lit(started.subscriptionId)}
               AND status = 'ACTIVE'`);

  const price = priceOf('credits-ia-50');
  const { orderId } = await api(I, 'POST', '/account/billing/checkout', {
    priceId: price,
    termsVersion: '2027-01-01',
  });
  const order = one(`SELECT o.total_cents AS total, c.external_id AS customer
                     FROM billing_order o JOIN payment_customer c ON c.user_id = o.user_id AND c.provider = o.provider
                     WHERE o.id = ${lit(orderId)} AND o.provider = 'STRIPE_TEST'`);
  assert.ok(order, 'an order on the test channel');

  // setup: the order paid (a real test payment; the hosted checkout page is not driven), as its webhook would mark it
  const payment = await payOrder(order.customer, order.total, orderId);
  exec(`UPDATE billing_order SET status = 'PAID', external_payment_id = ${lit(payment)}, paid_at = now()
        WHERE id = ${lit(orderId)};`);

  // the same account, administrator with its second factor (a step-up before each sensitive action)
  const secret = await becomeAdmin(I, email, password);
  await stepUp(I, secret);
  await api(I, 'POST', `/admin/billing/orders/${orderId}/refund`, {
    amountCents: 1000,
    reason: 'test d’acceptance : remboursement partiel',
  });
  await until(
    `SELECT 1 FROM billing_order WHERE id = ${lit(orderId)} AND status = 'PARTIALLY_REFUNDED'
     AND refunded_cents = 1000`,
    { timeoutMs: 120_000 },
  );

  await stepUp(I, secret);
  await api(I, 'POST', `/admin/billing/orders/${orderId}/refund`, {
    reason: 'test d’acceptance : le reste',
  });
  await until(
    `SELECT 1 FROM billing_order WHERE id = ${lit(orderId)} AND status = 'REFUNDED'
     AND refunded_cents = ${order.total}`,
    { timeoutMs: 120_000 },
  );

  // Stripe holds both refunds; the client was told twice; nothing failed
  const refunds = await stripe('GET', `/v1/refunds?payment_intent=${payment}`);
  assert.equal(refunds.body.data.length, 2);
  assert.equal(
    one(`SELECT count(*) AS n FROM email_outbox WHERE user_id = ${lit(user)}
         AND template = 'BILLING_REFUND_ISSUED'`).n,
    2,
  );
  assert.equal(
    one(`SELECT count(*) AS n FROM payment_event WHERE provider = 'STRIPE_TEST' AND status = 'FAILED'
         AND payload::text LIKE ${lit(`%${payment}%`)}`).n,
    0,
  );
});
