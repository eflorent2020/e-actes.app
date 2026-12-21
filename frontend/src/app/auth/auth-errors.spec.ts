import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { authErrorMessage } from './auth-errors';

/** authErrorMessage : complexité cognitive 7 (> 5, AGENT.md) → tests requis. */
const problem = (code: string, status = 400) => ({
  type: 'about:blank',
  title: 'Bad Request',
  status,
  code,
});

const httpError = (status: number, error: unknown, headers?: HttpHeaders) =>
  new HttpErrorResponse({ status, error, headers });

describe('authErrorMessage', () => {
  it('réseau coupé : message de connexion, pas de détail technique', () => {
    expect(authErrorMessage(httpError(0, null))).toBe(
      'Impossible de joindre le serveur. Vérifiez votre connexion.',
    );
  });

  it.each([new Error('boom'), httpError(500, 'html'), httpError(400, { detail: 'sans code' })])(
    'erreur sans problem details → message générique (%#)',
    (err) => {
      expect(authErrorMessage(err)).toBe('Une erreur est survenue. Réessayez.');
    },
  );

  it('traduit les codes stables du contrat', () => {
    expect(authErrorMessage(httpError(401, problem('INVALID_CREDENTIALS', 401)))).toBe(
      'Email ou mot de passe incorrect.',
    );
    expect(authErrorMessage(httpError(403, problem('EMAIL_NOT_VERIFIED', 403)))).toBe(
      'Cette adresse n’est pas encore confirmée.',
    );
    expect(authErrorMessage(httpError(400, problem('INVALID_TOKEN')))).toBe(
      'Ce lien est invalide ou a expiré.',
    );
  });

  it('429 : annonce le délai Retry-After en minutes, arrondi au-dessus', () => {
    const headers = new HttpHeaders({ 'Retry-After': '120' });
    expect(authErrorMessage(httpError(429, problem('RATE_LIMITED', 429), headers))).toBe(
      'Trop de tentatives. Réessayez dans 2 min.',
    );
    expect(authErrorMessage(httpError(429, problem('RATE_LIMITED', 429)))).toBe(
      'Trop de tentatives. Patientez un moment avant de réessayer.',
    );
  });

  it('code inconnu du contrat → message générique', () => {
    expect(authErrorMessage(httpError(400, problem('NOUVEAU_CODE')))).toBe(
      'Une erreur est survenue. Réessayez.',
    );
  });
});
