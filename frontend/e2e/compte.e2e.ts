import { expect, test } from '@playwright/test';

import { EMAIL_LINK_PATHS } from '../src/app/routes';
import { expectAccessible } from './a11y';
import { PASSWORD, confirmedAccount, hydrated, mailLink, uniqueEmail } from './stack';

test('chaque chemin envoyé par email aboutit à une page', async ({ request, baseURL }) => {
  for (const path of EMAIL_LINK_PATHS) {
    const res = await request.get(`${baseURL}${path}`);
    expect(res.status(), path).toBe(200);
  }
});

/**
 * Un seul compte pour tout le parcours : l'API limite les emails à 10 par heure et par adresse IP (inscription,
 * suppression…), et chaque exécution doit pouvoir être relancée.
 */
test('espace client : retour après connexion, onglets, profil, sécurité, suppression par l’email', async ({
  page,
  request,
}) => {
  const email = uniqueEmail('client');
  await confirmedAccount(request, email);

  // Anonyme : la rubrique demandée renvoie à la connexion, qui y ramène.
  await page.goto('/compte/sauvegardes');
  await expect(page).toHaveURL(/\/compte\/connexion\?retour=%2Fcompte%2Fsauvegardes/);
  await hydrated(page);
  await page.getByLabel('Adresse email').fill(email);
  await page.getByLabel('Mot de passe', { exact: true }).fill(PASSWORD);
  await page.getByRole('button', { name: 'Se connecter' }).click();
  await expect(page).toHaveURL(/\/compte\/sauvegardes$/);
  await expect(page.getByRole('tab', { name: 'Sauvegardes' })).toHaveAttribute(
    'aria-selected',
    'true',
  );

  // Sans le rôle ADMIN : page 403 sobre, aucune console.
  await page.goto('/admin');
  await expect(page.getByRole('heading', { name: 'Accès réservé' })).toBeVisible();
  await expect(page.getByRole('navigation', { name: 'Administration' })).toHaveCount(0);

  await page.goto('/compte');
  await expect(page.getByRole('heading', { name: 'Mon compte' })).toBeVisible();
  await expectAccessible(page);

  // Profil, puis reprise de la page demandée (?retour=).
  await page.goto('/compte/profil?retour=/compte/appareils');
  await hydrated(page);
  await page.getByLabel('Raison sociale').fill('Cabinet E2E');
  await page.getByLabel('Adresse de facturation').fill('1 rue du Test\n75001 Paris');
  await page.getByLabel('SIREN').fill('732 829 320');
  await page.getByRole('button', { name: 'Enregistrer' }).click();
  await expect(page.getByText(/Informations enregistrées/)).toBeVisible();
  await expect(page.getByLabel('SIREN')).toHaveValue('732829320');
  await expectAccessible(page);
  await page.getByRole('link', { name: 'Reprendre là où vous en étiez' }).click();
  await expect(page).toHaveURL(/\/compte\/appareils$/);

  // Onglets au clavier.
  await page.getByRole('tab', { name: 'Appareils' }).focus();
  await page.keyboard.press('ArrowRight');
  await expect(page).toHaveURL(/\/compte\/sauvegardes$/);

  // Demande de suppression : dialogue avec saisie de confirmation, puis lien de l'email.
  await page.goto('/compte/securite');
  await hydrated(page);
  await expectAccessible(page);
  await page.getByLabel('Votre mot de passe').fill(PASSWORD);
  await page.getByRole('button', { name: 'Supprimer mon compte…' }).click();
  const dialog = page.getByRole('dialog', { name: 'Supprimer votre compte ?' });
  await expect(dialog).toBeVisible();
  const send = dialog.getByRole('button', { name: 'Envoyer le lien de suppression' });
  await expect(send).toBeDisabled();
  await dialog.getByLabel(/Pour confirmer/).fill('supprimer');
  await send.click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText(/Un email de confirmation vient de partir/)).toBeVisible();

  const link = await mailLink(email, '/compte/supprimer');
  await page.goto(link.replace(/^.*?\/compte/, '/compte'));
  await hydrated(page);
  await page.getByRole('button', { name: 'Supprimer définitivement mon compte' }).click();
  await expect(page.getByRole('heading', { name: 'Compte supprimé' })).toBeVisible();

  // Le lien a servi : il ne sert plus.
  await page.reload();
  await hydrated(page);
  await page.getByRole('button', { name: 'Supprimer définitivement mon compte' }).click();
  await expect(page.getByText(/Ce lien n’est pas valide/)).toBeVisible();
});
