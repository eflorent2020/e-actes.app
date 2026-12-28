// The Stripe test account (a test key only: a live key is refused here). Its hosted payment page is protected
// against bots (hCaptcha): the tests do not fill it in. They pay as that page would, through Stripe's test API with
// its published test card (`pm_card_visa`), and with the metadata our checkout gives the subscription, so that
// the site activates it on Stripe's real webhooks. The teardown deletes the customers (cancelling subscriptions).
const KEY = process.env.ACCEPTANCE_STRIPE_TEST_KEY ?? '';
const VERSION = '2026-12-16.endive'; // StripeProvider.API_VERSION

async function stripe(method, path, form) {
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

/** The subscription our checkout opened (row INCOMPLETE), paid with the test card. */
export async function payTestSubscription({ customer, priceRef, row, priceId, userId }) {
  const pm = await stripe('POST', '/v1/payment_methods/pm_card_visa/attach', { customer });
  if (pm.status !== 200) throw new Error(`Stripe attach: ${JSON.stringify(pm.body)}`);
  const sub = await stripe('POST', '/v1/subscriptions', {
    customer,
    'items[0][price]': priceRef,
    default_payment_method: pm.body.id,
    payment_behavior: 'error_if_incomplete',
    'metadata[subscription_row]': row,
    'metadata[price_id]': priceId,
    'metadata[user_id]': userId,
  });
  if (sub.status !== 200) throw new Error(`Stripe subscription: ${JSON.stringify(sub.body)}`);
  return sub.body.id;
}

export async function deleteCustomer(customerId) {
  const res = await stripe('DELETE', `/v1/customers/${encodeURIComponent(customerId)}`);
  if (res.status !== 200 && res.status !== 404)
    throw new Error(`Stripe: ${res.status} ${JSON.stringify(res.body)}`);
}
