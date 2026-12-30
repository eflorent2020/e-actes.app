// The Stripe test account (a test key only: a live key is refused here). Its hosted payment page is protected
// against bots (hCaptcha): the tests do not fill it in. They pay as that page would, through Stripe's test API with
// its published test card (`pm_card_visa`), and with the metadata our checkout gives the subscription, so that
// the site activates it on Stripe's real webhooks. The teardown deletes the customers (cancelling subscriptions).
const KEY = process.env.ACCEPTANCE_STRIPE_TEST_KEY ?? '';
const VERSION = '2026-12-16.endive'; // StripeProvider.API_VERSION

export async function stripe(method, path, form) {
  if (!/^(sk|rk)_test_/.test(KEY)) {
    throw new Error(
      'ACCEPTANCE_STRIPE_TEST_KEY: a Stripe test key (sk_test_… or rk_test_…) is required',
    );
  }
  const res = await fetch(`https://api.stripe.com${path}`, {
    method,
    headers: { Authorization: `Bearer ${KEY}`, 'Stripe-Version': VERSION },
    body: form ? new URLSearchParams(form) : undefined,
  });
  return { status: res.status, body: await res.json() };
}

function ok(res, what) {
  if (res.status !== 200)
    throw new Error(`Stripe ${what}: ${res.status} ${JSON.stringify(res.body)}`);
  return res.body;
}

/** A test card attached to the customer: `pm_card_visa`, or `pm_card_chargeCustomerFail` (attaches, then declines). */
export async function attachCard(customer, card = 'pm_card_visa') {
  return ok(await stripe('POST', `/v1/payment_methods/${card}/attach`, { customer }), 'attach').id;
}

/**
 * The subscription our checkout opened (row INCOMPLETE), paid with the test card, with the metadata and trial our
 * checkout would give it (StripeProvider#createSubscriptionCheckout).
 */
export async function payTestSubscription({
  customer,
  priceRef,
  row,
  priceId,
  userId,
  trialDays = 0,
  paymentMethod = null,
}) {
  const pm = paymentMethod ?? (await attachCard(customer));
  const form = {
    customer,
    'items[0][price]': priceRef,
    default_payment_method: pm,
    // a SEPA debit is confirmed later (processing): the subscription then waits for its first invoice
    payment_behavior: paymentMethod ? 'allow_incomplete' : 'error_if_incomplete',
    'metadata[subscription_row]': row,
    'metadata[price_id]': priceId,
    'metadata[user_id]': userId,
  };
  if (trialDays > 0) {
    form.trial_period_days = String(trialDays);
    form['trial_settings[end_behavior][missing_payment_method]'] = 'cancel';
  }
  return ok(await stripe('POST', '/v1/subscriptions', form), 'subscription').id;
}

/**
 * A one-off payment of `amount` cents with a test card, as the checkout page of an order would take it (the
 * payment carries the order's id): the hosted page is hCaptcha-protected and not driven by the tests.
 */
export async function payOrder(customer, amount, orderId) {
  const pi = ok(
    await stripe('POST', '/v1/payment_intents', {
      customer,
      amount: String(amount),
      currency: 'eur',
      payment_method: await attachCard(customer),
      confirm: 'true',
      off_session: 'true',
      'metadata[order_id]': orderId,
    }),
    'payment intent',
  );
  if (pi.status !== 'succeeded') throw new Error(`payment ${pi.id}: ${pi.status}`);
  return pi.id;
}

/** The card the subscription is charged with from now on. */
export async function setDefaultCard(customer, subscription, pm) {
  ok(
    await stripe('POST', `/v1/customers/${customer}`, {
      'invoice_settings[default_payment_method]': pm,
    }),
    'customer',
  );
  ok(
    await stripe('POST', `/v1/subscriptions/${subscription}`, { default_payment_method: pm }),
    'subscription',
  );
}

/**
 * A SEPA debit mandate on Stripe's published test IBAN (test mode only: the key is checked above), accepted
 * offline as the checkout page's mandate text would be.
 */
export async function sepaMandate(customer, email) {
  const si = ok(
    await stripe('POST', '/v1/setup_intents', {
      customer,
      confirm: 'true',
      'allowed_payment_method_types[0]': 'sepa_debit',
      'payment_method_data[type]': 'sepa_debit',
      'payment_method_data[sepa_debit][iban]': 'FR1420041010050500013M02606',
      'payment_method_data[billing_details][name]': 'Cabinet Acceptance',
      'payment_method_data[billing_details][email]': email,
      'mandate_data[customer_acceptance][type]': 'offline',
    }),
    'setup intent',
  );
  return si.payment_method;
}

/** The ids of a customer's charges and payments (their disputes' and refunds' events name no row of ours). */
export async function paymentIds(customer) {
  const list = ok(
    await stripe('GET', `/v1/charges?limit=100&customer=${encodeURIComponent(customer)}`),
    'charges',
  );
  return (list.data ?? []).flatMap((c) => [c.id, c.payment_intent].filter(Boolean));
}

// --- test clocks: a subscription's months in minutes (Stripe's recommended way to test renewals and trials)

const CLOCK_PREFIX = 'alex-acceptance';

/** A test clock frozen now, and a customer living on it. */
export async function clockCustomer(email) {
  const now = Math.floor(Date.now() / 1000);
  const clock = ok(
    await stripe('POST', '/v1/test_helpers/test_clocks', {
      frozen_time: String(now),
      name: `${CLOCK_PREFIX} ${email}`,
    }),
    'test clock',
  );
  const customer = ok(
    await stripe('POST', '/v1/customers', { email, test_clock: clock.id }),
    'customer',
  );
  return { clock: clock.id, customer: customer.id, now };
}

/** Moves the clock to `time` (seconds) and waits until Stripe has played everything up to it. */
export async function advance(clock, time) {
  ok(
    await stripe('POST', `/v1/test_helpers/test_clocks/${clock}/advance`, {
      frozen_time: String(time),
    }),
    'advance',
  );
  for (let i = 0; i < 120; i++) {
    const c = ok(await stripe('GET', `/v1/test_helpers/test_clocks/${clock}`), 'clock');
    if (c.status === 'ready') return;
    if (c.status === 'internal_failure') throw new Error(`test clock ${clock} failed`);
    await new Promise((r) => setTimeout(r, 2000));
  }
  throw new Error(`test clock ${clock} still advancing`);
}

/** The acceptance runs' test clocks (deleting one deletes its customers and subscriptions). */
export async function deleteClocks() {
  const list = ok(await stripe('GET', '/v1/test_helpers/test_clocks?limit=100'), 'clocks');
  for (const c of list.data ?? []) {
    if (c.name?.startsWith(CLOCK_PREFIX))
      await stripe('DELETE', `/v1/test_helpers/test_clocks/${c.id}`);
  }
}

/**
 * Expires a customer's open checkout sessions. Deleting the customer does not close them: they would expire on their
 * own 24 h later, and their `checkout.session.expired` would reach the site for orders the cleanup has deleted.
 */
export async function expireOpenCheckouts(customer) {
  const list = ok(
    await stripe(
      'GET',
      `/v1/checkout/sessions?limit=100&status=open&customer=${encodeURIComponent(customer)}`,
    ),
    'checkout sessions',
  );
  for (const s of list.data ?? []) {
    const res = await stripe('POST', `/v1/checkout/sessions/${encodeURIComponent(s.id)}/expire`);
    if (res.status !== 200 && res.status !== 400)
      throw new Error(`Stripe expire: ${res.status} ${JSON.stringify(res.body)}`); // 400: no longer open
  }
}

export async function deleteCustomer(customerId) {
  const res = await stripe('DELETE', `/v1/customers/${encodeURIComponent(customerId)}`);
  if (res.status !== 200 && res.status !== 404)
    throw new Error(`Stripe: ${res.status} ${JSON.stringify(res.body)}`);
}
