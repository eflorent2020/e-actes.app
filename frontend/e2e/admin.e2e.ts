import { expect, test } from '@playwright/test';

import { expectAccessible } from './a11y';
import { confirmedAccount, freshCode, hydrated, login, logout, sql, uniqueEmail } from './stack';

test('administrateur : inscription du second facteur, connexion par code, action sensible ⚿', async ({
  page,
  request,
  context,
}) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write']);
  const email = uniqueEmail('admin');
  await confirmedAccount(request, email);
  sql(`UPDATE alex.app_user SET roles = ARRAY['USER','ADMIN'] WHERE email = '${email}'`);

  // Sans facteur : la console renvoie à l'inscription.
  await login(page, email, '/admin');
  await expect(page).toHaveURL(/\/admin\/securite$/);
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Commencer' }).click();
  await page.getByLabel('Votre mot de passe').fill('e2e-mot-de-passe-solide');
  await page.getByRole('button', { name: 'Continuer' }).click();

  await expect(page.getByRole('img', { name: /QR code/ })).toBeVisible();
  const secret = (await page.locator('.otp-scan pre').textContent())!.trim();
  await page.getByLabel('Code affiché par l’application').fill(await freshCode(secret));
  await page.getByRole('button', { name: 'Activer' }).click();

  // Codes de secours : impossible de fermer sans les avoir copiés.
  const done = page.getByRole('button', { name: 'J’ai conservé ces informations' });
  await expect(done).toBeDisabled();
  await page.getByRole('button', { name: 'Copier' }).click();
  await expect(done).toBeEnabled();
  await done.click();
  await expect(page.getByRole('heading', { name: /Double authentification active/ })).toBeVisible();

  // Nouvelle connexion : étape « code », code faux puis juste.
  await logout(page);
  await login(page, email, '/admin');
  await expect(page.getByRole('heading', { name: 'Code de l’application' })).toBeVisible();
  const code = page.getByLabel('Code de l’application d’authentification');
  await code.fill('000 000');
  await expect(page.getByText(/Code incorrect/)).toBeVisible();
  const right = await freshCode(secret);
  await code.fill(`${right.slice(0, 3)} ${right.slice(3)}`); // collé avec une espace, envoyé au 6e chiffre
  await expect(page).toHaveURL(/\/admin$/);
  await expect(page.getByRole('heading', { name: 'Cockpit' })).toBeVisible();
  await expectAccessible(page);

  // Action sensible sans re-vérification récente : dialogue, code, requête rejouée sans second clic.
  sql(
    `UPDATE alex.user_session SET mfa_step_up_at = now() - interval '10 minutes'
     WHERE user_id = (SELECT id FROM alex.app_user WHERE email = '${email}')`,
  );
  await page.goto('/admin/securite');
  await hydrated(page);
  await page.getByRole('button', { name: 'Nouveaux codes de secours' }).click();
  const dialog = page.getByRole('dialog', { name: 'Confirmez avec votre application' });
  await expect(dialog).toBeVisible();
  await dialog.getByLabel('Code de l’application d’authentification').fill(await freshCode(secret));
  await expect(dialog).toBeHidden();
  await expect(page.getByRole('region', { name: 'Codes de secours', exact: true })).toBeVisible();
  await expect(page.getByText(/Actions sensibles déverrouillées/)).toBeVisible();

  // Banc d'essai des composants : accessible lui aussi.
  await page.goto('/admin/composants');
  await expect(page.getByText('Latence p95 par route (ms)')).toBeVisible();
  await expectAccessible(page);
});
