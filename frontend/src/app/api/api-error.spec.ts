import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError, NETWORK_ERROR, TIMEOUT, UNKNOWN_ERROR, toApiError } from './api-error';

/** toApiError : complexité cognitive > 5 (AGENT.md) → tests requis. */
const httpError = (status: number, error: unknown, headers?: HttpHeaders) =>
  new HttpErrorResponse({ status, error, headers });

describe('toApiError', () => {
  it('problem details complet : statut, code, erreurs de champ', () => {
    const err = toApiError(
      httpError(400, {
        type: 'about:blank',
        title: 'Bad Request',
        status: 400,
        code: 'VALIDATION_FAILED',
        errors: [{ field: 'siren', code: 'INVALID_SIREN' }],
      }),
    );
    expect(err).toBeInstanceOf(ApiError);
    expect(err.status).toBe(400);
    expect(err.code).toBe('VALIDATION_FAILED');
    expect(err.fieldErrors).toEqual([{ field: 'siren', code: 'INVALID_SIREN' }]);
    expect(err.unreachable).toBe(false);
  });

  it('réponse sans code (page de proxy, corps vide) → UNKNOWN_ERROR, problème null', () => {
    for (const body of ['<html>Bad Gateway</html>', null, { detail: 'sans code' }]) {
      const err = toApiError(httpError(502, body));
      expect(err.code).toBe(UNKNOWN_ERROR);
      expect(err.problem).toBeNull();
      expect(err.serverFault).toBe(true);
      expect(err.fieldErrors).toEqual([]);
    }
  });

  it('serveur injoignable (statut 0) → NETWORK_ERROR', () => {
    const err = toApiError(httpError(0, new ProgressEvent('error')));
    expect(err.code).toBe(NETWORK_ERROR);
    expect(err.unreachable).toBe(true);
  });

  it('délai dépassé (TimeoutError de rxjs) → TIMEOUT', () => {
    const timeout = Object.assign(new Error('Timeout has occurred'), { name: 'TimeoutError' });
    expect(toApiError(timeout).code).toBe(TIMEOUT);
    expect(toApiError(timeout).unreachable).toBe(true);
  });

  it('Retry-After : secondes valides seulement', () => {
    const problem = { code: 'RATE_LIMITED', status: 429 };
    const at = (value: string) =>
      toApiError(httpError(429, problem, new HttpHeaders({ 'Retry-After': value }))).retryAfter;
    expect(at('90')).toBe(90);
    expect(at('0')).toBeNull();
    expect(at('Wed, 21 Oct 2026 07:28:00 GMT')).toBeNull();
    expect(toApiError(httpError(429, problem)).retryAfter).toBeNull();
  });

  it('un ApiError est rendu tel quel ; toute autre exception devient NETWORK_ERROR', () => {
    const err = new ApiError(403, 'STEP_UP_REQUIRED', { code: 'STEP_UP_REQUIRED' });
    expect(toApiError(err)).toBe(err);
    expect(toApiError(new TypeError('Failed to fetch')).code).toBe(NETWORK_ERROR);
    expect(toApiError('boom').code).toBe(NETWORK_ERROR);
  });
});
