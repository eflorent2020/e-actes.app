// The site's API, called from the browser's page (same origin, its session cookie and XSRF token): the scenarios
// that test the billing's life over time set the account up this way, the subscription test covering the forms.
import { makeTester } from './accounts.js';
import { emailToken } from './db.js';

/** `fetch` in the page; returns the JSON answer (or throws with the status). */
export async function api(I, method, path, body) {
  const out = await I.executeScript(
    async ({ method, path, body }) => {
      const xsrf = decodeURIComponent(document.cookie.match(/XSRF-TOKEN=([^;]+)/)?.[1] ?? '');
      const res = await fetch(`/api${path}`, {
        method,
        headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': xsrf },
        body: body === undefined ? undefined : JSON.stringify(body),
      });
      const text = await res.text();
      return { status: res.status, text };
    },
    { method, path, body },
  );
  if (out.status >= 400)
    throw new Error(`${method} ${path}: ${out.status} ${out.text.slice(0, 300)}`);
  return out.text ? JSON.parse(out.text) : null;
}

/** A confirmed account, billing tester, logged in in the browser (register, then the email link). */
export async function signUp(I, email, password) {
  await I.amOnPage('/');
  await api(I, 'GET', '/auth/csrf');
  await api(I, 'POST', '/auth/register', { email, password, locale: 'fr', acceptTerms: true });
  makeTester(email);
  await api(I, 'POST', '/auth/verify-email', { token: emailToken(email) });
}

/** A valid SIREN (Luhn), different each time: a trial is one per SIREN. */
export function siren() {
  for (;;) {
    const d = Array.from({ length: 9 }, () => Math.floor(Math.random() * 10));
    const sum = d.reduce((s, v, i) => s + (i % 2 ? (v * 2 > 9 ? v * 2 - 9 : v * 2) : v), 0);
    if (sum % 10 === 0) return d.join('');
  }
}
