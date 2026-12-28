import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { createHmac } from 'node:crypto';

import { type APIRequestContext, type Page, expect } from '@playwright/test';

/**
 * Accès à la pile locale pour les parcours : API, conteneurs (emails en mode log, base), comptes de test et codes
 * TOTP. Uniquement des valeurs de test, créées à chaque exécution.
 */
export const API = process.env['E2E_API'] ?? 'http://localhost:8095/api';
const API_CONTAINER = process.env['E2E_API_CONTAINER'] ?? 'alex-api-1';
const DB_CONTAINER = process.env['E2E_DB_CONTAINER'] ?? 'alex-db-1';

export const PASSWORD = 'e2e-mot-de-passe-solide';

export function uniqueEmail(prefix: string): string {
  return `${prefix}.${Date.now()}.${Math.floor(Math.random() * 1e4)}@test.local`;
}

/** Un SIREN de test valide (clé de Luhn) et nouveau à chaque exécution : l'essai n'est accordé qu'une fois par SIREN. */
export function uniqueSiren(): string {
  const base = String(Math.floor(Math.random() * 1e8)).padStart(8, '0');
  for (let check = 0; check < 10; check++) {
    const digits = base + check;
    const sum = [...digits].reverse().reduce((t, c, i) => {
      let d = Number(c);
      if (i % 2) d = d * 2 > 9 ? d * 2 - 9 : d * 2;
      return t + d;
    }, 0);
    if (sum % 10 === 0) return digits;
  }
  throw new Error('SIREN introuvable');
}

/** Une requête SQL sur la base locale (rôles, horloge de la re-vérification). */
export function sql(query: string): string {
  return execFileSync(
    'docker',
    ['exec', DB_CONTAINER, 'psql', '-U', 'alex', '-d', 'alex', '-tAc', query],
    {
      encoding: 'utf8',
    },
  ).trim();
}

/** Le catalogue, le plan d'essai et le vendeur de démonstration (scripts/dev-seed-catalog.sql, idempotent). */
export function seedCatalog(): void {
  execFileSync('docker', ['exec', '-i', DB_CONTAINER, 'psql', '-q', '-U', 'alex', '-d', 'alex'], {
    input: readFileSync(resolve(process.cwd(), '../scripts/dev-seed-catalog.sql')),
  });
}

/** Le prestataire de paiement de test (`fake`) : paie une page de paiement, comme si la banque confirmait. */
export async function fakePay(request: APIRequestContext, checkoutUrl: string): Promise<void> {
  const id = checkoutUrl.match(/fcs_[A-Za-z0-9-]+/)?.[0];
  if (!id) throw new Error(`pas de page de paiement dans ${checkoutUrl}`);
  const res = await request.post(`${API}/payments/fake/checkout/${id}/pay`);
  expect(res.status()).toBe(200);
}

/** Le dernier lien `path?token=…` envoyé à `email` (emails imprimés dans le journal de l'API, mode log). */
export async function mailLink(email: string, path: string): Promise<string> {
  const re = new RegExp(`${path.replace(/[/]/g, '\\/')}\\?token=[A-Za-z0-9_-]+`, 'g');
  for (let i = 0; i < 40; i++) {
    const logs = execFileSync('docker', ['logs', '--since', '10m', API_CONTAINER], {
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    const block = logs.split(`to=${email}`).slice(1).join('\n');
    const links = block.match(re);
    if (links?.length) return links[links.length - 1];
    await new Promise((r) => setTimeout(r, 1000));
  }
  throw new Error(`aucun lien ${path} envoyé à ${email}`);
}

async function csrf(request: APIRequestContext): Promise<string> {
  const res = await request.get(`${API}/auth/csrf`);
  const cookie = res.headers()['set-cookie'] ?? '';
  const match = cookie.match(/XSRF-TOKEN=([^;]+)/);
  if (!match) throw new Error('pas de cookie XSRF-TOKEN');
  return decodeURIComponent(match[1]);
}

/** Un compte confirmé, créé par l'API (inscription puis lien de l'email). */
export async function confirmedAccount(request: APIRequestContext, email: string): Promise<void> {
  const token = await csrf(request);
  const headers = { 'X-XSRF-TOKEN': token };
  const reg = await request.post(`${API}/auth/register`, {
    headers,
    data: { email, password: PASSWORD, locale: 'fr', acceptTerms: true },
  });
  expect(reg.status()).toBe(202);
  const link = await mailLink(email, '/compte/confirmer');
  const verify = await request.post(`${API}/auth/verify-email`, {
    headers,
    data: { token: link.split('token=')[1] },
  });
  expect(verify.status()).toBe(200);
}

/**
 * Attend que l'application ait pris la main sur la page pré-rendue : avant, un clic sur « Se connecter »
 * soumettrait le formulaire HTML lui-même (rechargement, `?retour=` perdu).
 */
export async function hydrated(page: Page): Promise<void> {
  await page.waitForLoadState('networkidle');
}

/** Connexion par le formulaire du site. */
export async function login(page: Page, email: string, retour = '/compte'): Promise<void> {
  await page.goto(`/compte/connexion?retour=${encodeURIComponent(retour)}`);
  await hydrated(page);
  await page.getByLabel('Adresse email').fill(email);
  await page.getByLabel('Mot de passe', { exact: true }).fill(PASSWORD);
  await page.getByRole('button', { name: 'Se connecter' }).click();
}

/** Déconnexion par l'API, avec les cookies de la page. */
export async function logout(page: Page): Promise<void> {
  await page.evaluate(async () => {
    const x = document.cookie.match(/XSRF-TOKEN=([^;]+)/)?.[1] ?? '';
    await fetch('/api/auth/logout', {
      method: 'POST',
      headers: { 'X-XSRF-TOKEN': decodeURIComponent(x) },
    });
    localStorage.removeItem('alex-session');
  });
}

function base32(secret: string): Buffer {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  let bits = '';
  for (const c of secret.replace(/=+$/, ''))
    bits += alphabet.indexOf(c).toString(2).padStart(5, '0');
  const bytes: number[] = [];
  for (let i = 0; i + 8 <= bits.length; i += 8) bytes.push(parseInt(bits.slice(i, i + 8), 2));
  return Buffer.from(bytes);
}

/** Le code TOTP (RFC 6238, SHA-1, 6 chiffres, 30 s) d'un pas donné. */
export function totp(secret: string, counter: number): string {
  const msg = Buffer.alloc(8);
  msg.writeBigUInt64BE(BigInt(counter));
  const h = createHmac('sha1', base32(secret)).update(msg).digest();
  const o = h[19] & 15;
  const n = ((h[o] & 127) << 24) | (h[o + 1] << 16) | (h[o + 2] << 8) | h[o + 3];
  return String(n % 1_000_000).padStart(6, '0');
}

let lastCounter = 0;

/**
 * Un code jamais utilisé (le serveur refuse un pas déjà servi) : le pas courant, ou le suivant (tolérance ± 1),
 * en attendant le pas d'après si les deux ont servi.
 */
export async function freshCode(secret: string): Promise<string> {
  for (;;) {
    const now = Math.floor(Date.now() / 30_000);
    const counter = Math.max(now, lastCounter + 1);
    if (counter <= now + 1) {
      lastCounter = counter;
      return totp(secret, counter);
    }
    await new Promise((r) => setTimeout(r, 2000));
  }
}
