// A firm subscribes and uses the service: account, email link, billing tester, payment on the Stripe test channel,
// rights, then the Obsidian plugin's assistant with the account's API key (support/plugin.js). Every step is
// awaited: the base is read and written between the browser's steps, in their order.
import assert from 'node:assert/strict';

import { makeTester, newAccount } from '../support/accounts.js';
import { emailToken, one, lit, until } from '../support/db.js';
import { ask, models } from '../support/plugin.js';
import { payTestSubscription } from '../support/stripe.js';

Feature('Souscription et service');

Scenario('créer un compte, payer en test, utiliser le service et l’assistant IA', async ({ I }) => {
  const { email, password } = newAccount();

  // --- the account: the site's form, then the email link (drawn in the base, as the server would send it)
  await I.amOnPage('/compte/inscription');
  await I.waitForElement('form', 10);
  await I.fillField('Adresse email', email);
  await I.fillField({ css: 'input[autocomplete="new-password"]' }, password);
  await I.checkOption({ css: 'input[formcontrolname="acceptTerms"]' });
  await I.click('Créer mon compte');
  await I.waitForText('Vérifiez votre boîte', 20);
  makeTester(email); // pays on the Stripe test channel (MODOP-Stripe.md), from the session the link opens
  await I.amOnPage(`/compte/confirmer?token=${emailToken(email)}`);
  await I.click('Confirmer mon adresse');
  await I.waitForText('Adresse confirmée', 20); // and logged in

  // --- the offer chosen on /tarifs without trial, the billing identity in the flow
  await I.amOnPage('/compte/abonnement?offre=cabinet-ia-essentiel&essai=0');
  await I.waitForText('Paiements de test', 30);
  await I.fillField('Raison sociale', 'Cabinet Acceptance');
  await I.fillField('Numéro et voie', '4 rue du Palais');
  await I.fillField('Code postal', '69002');
  await I.fillField('Ville', 'Lyon');
  await I.fillField('SIREN', '552100554');
  await I.click('Enregistrer et continuer');
  // the recap once the profile is saved (the offer card above it shows its price from the start)
  await I.waitForElement({ css: '.checkout input[type="checkbox"]' }, 30);
  await I.see('58,80', '.checkout');
  await I.checkOption({ css: '.checkout input[type="checkbox"]' });
  await I.click({ css: '.checkout button.btn--primary' });

  // --- Stripe's test page is reached; it is protected against bots (hCaptcha), so the payment goes through
  // Stripe's test API with the test card, with our checkout's metadata (support/stripe.js)
  await I.waitInUrl('checkout.stripe.com', 30);
  const pending = await until(`
    SELECT s.id AS row, s.price_id, s.user_id, c.external_id AS customer, p.external_price_ref_test AS price_ref
    FROM billing_subscription s JOIN app_user u ON u.id = s.user_id
    JOIN payment_customer c ON c.user_id = u.id AND c.provider = 'STRIPE_TEST'
    JOIN billing_price p ON p.id = s.price_id
    WHERE u.email = ${lit(email)} AND s.status = 'INCOMPLETE'`);
  await payTestSubscription({
    customer: pending.customer,
    priceRef: pending.price_ref,
    row: pending.row,
    priceId: pending.price_id,
    userId: pending.user_id,
  });
  await I.amOnPage(`/compte/abonnement?abonnement=${pending.row}`);

  // --- back on the site: active once Stripe's webhook is processed
  await I.waitForText('Bienvenue', 60);
  const sub = await until(`
    SELECT s.status, s.provider FROM billing_subscription s JOIN app_user u ON u.id = s.user_id
    WHERE u.email = ${lit(email)} AND s.status = 'ACTIVE'`);
  assert.equal(sub.provider, 'STRIPE_TEST');
  const roles = one(
    `SELECT array_to_string(roles, ',') AS r FROM app_user WHERE email = ${lit(email)}`,
  ).r;
  assert.match(roles, /CUSTOMER/);
  assert.match(roles, /LLM_ROUTER/);
  const invoice = await until(`
    SELECT i.number FROM invoice i JOIN app_user u ON u.id = i.user_id WHERE u.email = ${lit(email)}`);
  assert.match(invoice.number, /^TEST-F\d{4}-\d{6}$/);

  // --- the service: the account's pages
  await I.amOnPage('/compte/factures');
  await I.waitForText(invoice.number, 20);
  await I.amOnPage('/compte/assistant-ia');
  await I.waitForText('Crédits', 20);

  // --- the assistant, as the Obsidian plugin uses it: an API key, the router's models, one question
  const key = await I.executeScript(async () => {
    const xsrf = decodeURIComponent(document.cookie.match(/XSRF-TOKEN=([^;]+)/)?.[1] ?? '');
    const headers = { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': xsrf };
    const config = await (await fetch('/api/account/llm/config')).json();
    const created = await fetch('/api/account/llm/keys', {
      method: 'POST',
      headers,
      body: JSON.stringify({ name: 'acceptance' }),
    });
    return { baseUrl: config.baseUrl, model: config.defaultModel, key: (await created.json()).key };
  });
  assert.match(key.key, /^alx_/);
  const available = await models(key.baseUrl, key.key);
  assert.ok(available.length > 0, 'the router offers models');
  const answer = await ask(
    key.baseUrl,
    key.key,
    key.model ?? available[0].id,
    'Réponds seulement : OK',
  );
  assert.ok(answer.trim().length > 0, 'the assistant answers');
});
