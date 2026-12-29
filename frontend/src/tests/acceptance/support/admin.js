// An acceptance administrator, through the site's real second factor (CONCEPTION-admin-otp.md): the role is given
// in the base (setup), then the account enrols its authenticator over the API, the codes computed here (RFC 6238,
// as authenticator apps do). The account is an acceptance account: `cleanup` removes it with everything else.
import { createHmac } from 'node:crypto';

import { exec, lit } from './db.js';
import { api } from './site.js';

const STEP = 30;

function base32(text) {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  let bits = '';
  for (const c of text.replace(/=+$/, '').toUpperCase()) {
    bits += alphabet.indexOf(c).toString(2).padStart(5, '0');
  }
  const bytes = [];
  for (let i = 0; i + 8 <= bits.length; i += 8) bytes.push(parseInt(bits.slice(i, i + 8), 2));
  return Buffer.from(bytes);
}

/** The 6-digit code of `step` (HMAC-SHA1, 30-second steps). */
export function totp(secret, step = Math.floor(Date.now() / 1000 / STEP)) {
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(step));
  const h = createHmac('sha1', base32(secret)).update(counter).digest();
  const o = h[h.length - 1] & 0xf;
  const n = ((h[o] & 0x7f) << 24) | (h[o + 1] << 16) | (h[o + 2] << 8) | h[o + 3];
  return String(n % 1_000_000).padStart(6, '0');
}

/** Waits for the next 30-second step: a code is used once, the next check needs a newer one. */
async function nextStep() {
  const now = Date.now() / 1000;
  await new Promise((r) => setTimeout(r, (STEP - (now % STEP) + 1) * 1000));
}

/** The logged-in account made administrator, its second factor enrolled: the session is verified. */
export async function becomeAdmin(I, email, password) {
  exec(`UPDATE app_user SET roles = array_append(roles, 'ADMIN')
        WHERE email = ${lit(email)} AND NOT 'ADMIN' = ANY (roles);`);
  const { secretBase32 } = await api(I, 'POST', '/auth/otp/enroll', { password });
  await api(I, 'POST', '/auth/otp/enroll/confirm', { code: totp(secretBase32) });
  return secretBase32;
}

/** A step-up (a sensitive action: a refund) with a fresh code. */
export async function stepUp(I, secret) {
  await nextStep();
  // the page may have moved meanwhile (the site's own session checks): a fresh page, its XSRF token
  await I.amOnPage('/');
  await api(I, 'GET', '/auth/csrf');
  await api(I, 'POST', '/auth/otp/step-up', { code: totp(secret) });
}
