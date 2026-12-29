// The other ways a payment goes, on the Stripe test channel: a SEPA direct debit (confirmed later, the site waits
// for it), and a card whose payment the bank disputes (the site must take the dispute without failing).
import assert from 'node:assert/strict';

import { newAccount } from '../support/accounts.js';
import { lit, one, until } from '../support/db.js';
import { api, signUp, siren } from '../support/site.js';
import { attachCard, payTestSubscription, sepaMandate, stripe } from '../support/stripe.js';

Feature('Moyens de paiement et contestations (canal de test Stripe)');

/** A tester with an offer's checkout opened (our row INCOMPLETE), paid with `paymentMethod(customer, email)`. */
async function subscribe(I, code, paymentMethod) {
  const { email, password } = newAccount();
  await signUp(I, email, password);
  const user = one(`SELECT id FROM app_user WHERE email = ${lit(email)}`).id;
  await api(I, 'PUT', '/account/billing', {
    company: 'Cabinet Paiement',
    address: { line1: '4 rue de la République', postalCode: '69002', city: 'Lyon' },
    siren: siren(),
  });
  const products = await api(I, 'GET', '/account/billing/products');
  const price = products.find((p) => p.product.code === code).product.prices[0].id;
  const started = await api(I, 'POST', '/account/billing/checkout', {
    priceId: price,
    trial: false,
    termsVersion: '2027-01-01',
  });
  const row = started.subscriptionId;
  const ids = one(`SELECT c.external_id AS customer, p.external_price_ref_test AS ref
                   FROM payment_customer c, billing_price p
                   WHERE c.user_id = ${lit(user)} AND c.provider = 'STRIPE_TEST' AND p.id = ${lit(price)}`);
  const pm = await paymentMethod(ids.customer, email);
  const subscription = await payTestSubscription({
    customer: ids.customer,
    priceRef: ids.ref,
    row,
    priceId: price,
    userId: user,
    paymentMethod: pm,
  });
  return { row, customer: ids.customer, subscription };
}

Scenario('prélèvement SEPA : en attente de confirmation, puis abonnement actif', async ({ I }) => {
  const s = await subscribe(I, 'cabinet-byok', sepaMandate);
  // SEPA debits are confirmed after a while (Stripe's test IBAN: within minutes)
  await until(`SELECT 1 FROM billing_subscription WHERE id = ${lit(s.row)} AND status = 'ACTIVE'`, {
    timeoutMs: 600_000,
    everyMs: 10_000,
  });
  await until(`SELECT 1 FROM invoice WHERE subscription_id = ${lit(s.row)}`);
});

Scenario(
  'contestation bancaire d’un paiement d’abonnement : prise en compte, sans échec',
  async ({ I }) => {
    // pm_card_createDispute: the payment succeeds, then the bank disputes it
    const s = await subscribe(I, 'cabinet-byok', (customer) =>
      attachCard(customer, 'pm_card_createDispute'),
    );
    await until(
      `SELECT 1 FROM billing_subscription WHERE id = ${lit(s.row)} AND status = 'ACTIVE'`,
    );
    const charges = await stripe('GET', `/v1/charges?limit=5&customer=${s.customer}`);
    const intent = charges.body.data[0].payment_intent;
    const event = await until(
      `SELECT status, error FROM payment_event WHERE provider = 'STRIPE_TEST' AND type = 'charge.dispute.created'
     AND payload::text LIKE ${lit(`%${intent}%`)}`,
      { timeoutMs: 180_000, everyMs: 5_000 },
    );
    assert.equal(event.status, 'IGNORED', `the dispute is taken, not failed: ${event.error}`);
    // the subscription is untouched: the admins decide (§F7)
    assert.equal(
      one(`SELECT status FROM billing_subscription WHERE id = ${lit(s.row)}`).status,
      'ACTIVE',
    );
  },
);
