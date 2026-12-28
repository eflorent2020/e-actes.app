import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError } from '../api/api-error';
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

  it.each([httpError(400, 'html'), httpError(400, { detail: 'sans code' })])(
    'erreur sans problem details → message générique (%#)',
    (err) => {
      expect(authErrorMessage(err)).toBe('Une erreur est survenue. Réessayez.');
    },
  );

  it('5xx sans problem details : le service est en cause, pas la saisie', () => {
    expect(authErrorMessage(httpError(502, 'Bad Gateway'))).toBe(
      'Le service rencontre un problème. Réessayez dans un instant.',
    );
  });

  it('délai dépassé, ou erreur qui n’est pas une réponse HTTP', () => {
    const timeout = Object.assign(new Error('Timeout has occurred'), { name: 'TimeoutError' });
    expect(authErrorMessage(timeout)).toBe('Le serveur met trop de temps à répondre. Réessayez.');
    expect(authErrorMessage(new Error('boom'))).toBe(
      'Impossible de joindre le serveur. Vérifiez votre connexion.',
    );
  });

  it('un ApiError déjà converti est traduit de la même façon', () => {
    const err = new ApiError(403, 'STEP_UP_REQUIRED', problem('STEP_UP_REQUIRED', 403));
    expect(authErrorMessage(err)).toBe('Cette action demande un code de votre application.');
  });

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

  it('429 : annonce le délai Retry-After (secondes sous la minute, sinon minutes arrondies au-dessus)', () => {
    const headers = new HttpHeaders({ 'Retry-After': '120' });
    expect(authErrorMessage(httpError(429, problem('RATE_LIMITED', 429), headers))).toBe(
      'Trop de tentatives. Réessayez dans 2 min.',
    );
    const soon = new HttpHeaders({ 'Retry-After': '45' });
    expect(authErrorMessage(httpError(429, problem('RATE_LIMITED', 429), soon))).toBe(
      'Trop de tentatives. Réessayez dans 45 s.',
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
