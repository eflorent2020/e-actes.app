import { type Page, expect, test } from '@playwright/test';

import { expectAccessible } from './a11y';
import {
  PASSWORD,
  confirmedAccount,
  fakePay,
  hydrated,
  login,
  seedCatalog,
  uniqueEmail,
  uniqueSiren,
} from './stack';

/**
 * Espace client (IMPLEMENTATION-espace-client.md, phase 10), contre la pile locale et le prestataire `fake` : un seul
 * compte pour tout le parcours (l'API limite les emails à 10 par heure et par IP).
 */
test.describe.configure({ mode: 'serial' });

/**
 * Clique un bouton qui envoie vers la page du prestataire et rend la réponse de `checkout` (lue au passage : le
 * navigateur quitte la page aussitôt) ; la page de paiement elle-même n'est pas suivie.
 */
async function checkout(
  page: Page,
  click: () => Promise<void>,
): Promise<{ checkoutUrl: string; orderId?: string; subscriptionId?: string }> {
  let answer: { checkoutUrl: string; orderId?: string; subscriptionId?: string } | null = null;
  await page.route('**/payments/fake/checkout/**', (route) =>
    route.fulfill({ status: 200, body: 'paiement de test' }),
  );
  await page.route('**/api/account/billing/checkout', async (route) => {
    const response = await route.fetch();
    answer = await response.json();
    await route.fulfill({ response });
  });
  await click();
  await expect.poll(() => answer !== null).toBe(true);
  await page.unroute('**/api/account/billing/checkout');
  return answer!;
}

test('espace client : essai, recharge et facture, clé API, sessions', async ({
  page,
  request,
  context,
  browser,
}) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write']);
  seedCatalog();
  const email = uniqueEmail('espace');
  await confirmedAccount(request, email);
  await login(page, email, '/compte/abonnement');

  // --- Souscription avec essai : profil dans le flux, récapitulatif, paiement, attente de l'état serveur.
  await expect(page.getByRole('heading', { name: 'Cabinet — IA Essentiel' })).toBeVisible();
  await expectAccessible(page);
  await page
    .getByRole('article')
    .filter({ hasText: 'IA Essentiel' })
    .getByRole('button', { name: /Essayer/ })
    .click();
  await page.getByLabel('Raison sociale').fill('Cabinet E2E');
  await page.getByLabel('Adresse de facturation').fill('4 rue du Test\n75004 Paris');
  await page.getByLabel('SIREN').fill(uniqueSiren());
  await page.getByRole('button', { name: 'Enregistrer et continuer' }).click();
  await expect(page.getByText(/aucun prélèvement avant le/)).toBeVisible();
  const start = page.getByRole('button', { name: 'Commencer l’essai gratuit' });
  await expect(start).toBeDisabled();
  await page.getByLabel(/J’accepte les conditions générales/).check();
  const sub = await checkout(page, () => start.click());
  await fakePay(request, sub.checkoutUrl);
  await page.goto(`/compte/abonnement?abonnement=${sub.subscriptionId}`);
  await expect(page.getByRole('heading', { name: /Bienvenue/ })).toBeVisible();
  await expect(page.getByRole('tab', { name: /Abonnement.*Essai · J-/ })).toBeVisible();

  // --- Recharge de crédits : réservée à l'offre IA (acquise avec l'essai), retour de paiement, facture.
  await page.goto('/compte/assistant-ia');
  await hydrated(page);
  await expect(page.getByRole('heading', { name: 'Crédits', exact: true })).toBeVisible();
  await expectAccessible(page);
  await page.locator('#credits').getByRole('button', { name: 'Acheter' }).click();
  await page
    .locator('#credits')
    .getByLabel(/J’accepte les conditions générales/)
    .check();
  const order = await checkout(page, () =>
    page
      .locator('#credits')
      .getByRole('button', { name: /^Payer/ })
      .click(),
  );
  await fakePay(request, order.checkoutUrl);
  await page.goto(`/compte/achats?commande=${order.orderId}`);
  await expect(page.getByText(/Paiement confirmé/)).toBeVisible();
  await expectAccessible(page);

  await page.goto('/compte/factures');
  await expect(page.getByText('Crédits IA — recharge 50 €')).toBeVisible();
  await expectAccessible(page);
  const pdf = await page
    .locator('a[download]')
    .filter({ hasText: 'PDF' })
    .first()
    .getAttribute('href');
  const res = await page.request.get(pdf!);
  expect(res.status()).toBe(200);
  expect(res.headers()['content-type']).toContain('application/pdf');

  // --- Clé API : affichée une fois, copiée, testée, régénérée (l'ancienne révoquée).
  await page.goto('/compte/assistant-ia');
  await hydrated(page);
  const keys = page.locator('#cles');
  await keys.getByLabel('Nom').fill('Copilot E2E');
  await keys.getByRole('button', { name: 'Créer la clé' }).click();
  const secret = (await keys.locator('.secret-once__value').textContent())!.trim();
  expect(secret).toMatch(/^alx_/);
  await expect(keys.getByRole('button', { name: 'J’ai copié la clé' })).toBeDisabled();
  await keys.getByRole('button', { name: 'Copier', exact: true }).click();
  await keys.getByRole('button', { name: 'J’ai copié la clé' }).click();
  expect(await page.content()).not.toContain(secret);

  await page.locator('#copilot').getByLabel('Collez votre clé').fill(secret);
  await page.locator('#copilot').getByRole('button', { name: 'Tester' }).click();
  await expect(
    page.locator('#copilot').getByText(/Clé valide|n’est pas encore ouvert/),
  ).toBeVisible();
  await expect(page.locator('#copilot').getByLabel('Collez votre clé')).toHaveValue('');

  await keys.getByRole('button', { name: 'Je ne retrouve plus ma clé' }).click();
  await keys.getByRole('button', { name: 'Je l’ai notée autrement' }).click();
  await keys.getByRole('button', { name: 'J’ai copié la clé' }).click();
  await expect(keys.getByText(/l’ancienne « Copilot E2E » est révoquée/)).toBeVisible();
  await expect(keys.locator('.docs li')).toHaveCount(1);

  // --- Vue d'ensemble, profil, sauvegardes, appareils : accessibles.
  for (const path of ['/compte', '/compte/profil', '/compte/sauvegardes', '/compte/appareils']) {
    await page.goto(path);
    await hydrated(page);
    await expectAccessible(page);
  }

  // --- Se déconnecter partout ailleurs : l'autre navigateur perd sa session, pas celui-ci.
  const other = await browser.newContext();
  const login2 = await other.request.get('/api/auth/csrf');
  const xsrf = decodeURIComponent(
    (login2.headers()['set-cookie'] ?? '').match(/XSRF-TOKEN=([^;]+)/)?.[1] ?? '',
  );
  expect(
    (
      await other.request.post('/api/auth/login', {
        headers: { 'X-XSRF-TOKEN': xsrf },
        data: { email, password: PASSWORD },
      })
    ).status(),
  ).toBe(200);
  await page.goto('/compte/securite');
  await hydrated(page);
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Se déconnecter partout ailleurs' }).click();
  await page
    .getByRole('dialog')
    .getByRole('button', { name: 'Fermer les autres sessions' })
    .click();
  await expect(page.getByText('Toutes les autres sessions sont fermées.')).toBeVisible();
  expect((await other.request.get('/api/account')).status()).toBe(401);
  expect((await page.request.get('/api/account')).status()).toBe(200);
  await other.close();
});

test('page de vente : prix pré-rendus, offres, FAQ ; accessible', async ({ page }) => {
  seedCatalog();
  await page.goto('/tarifs');
  await expect(page.getByRole('heading', { name: 'Cabinet — IA Essentiel' })).toBeVisible();
  await expect(page.getByText(/49,00\s€\sHT/)).toBeVisible();
  await expect(page.getByText('Questions fréquentes')).toBeVisible();
  // la recharge de crédits n'est proposée que dans le compte
  await expect(page.getByText('Crédits IA — recharge 50 €')).toHaveCount(0);
  await expectAccessible(page);
});
