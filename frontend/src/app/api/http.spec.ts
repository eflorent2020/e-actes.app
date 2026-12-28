import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from './api-error';
import { API_TIMEOUT_MS, ApiClient } from './http';

function clearXsrfCookie(): void {
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
}

describe('ApiClient', () => {
  let http: HttpTestingController;
  let api: ApiClient;

  beforeEach(() => {
    clearXsrfCookie();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(ApiClient);
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
    clearXsrfCookie();
    vi.useRealTimers();
  });

  it('préfixe /api et omet les paramètres undefined', () => {
    api.get('/admin/users', { q: 'cabinet', page: 0, role: undefined }).subscribe();
    const req = http.expectOne((r) => r.url === '/api/admin/users');
    expect(req.request.params.keys()).toEqual(['q', 'page']);
    expect(req.request.params.get('page')).toBe('0');
    req.flush([]);
  });

  it('écriture sans cookie XSRF : un seul GET /api/auth/csrf, partagé, avant les POST', () => {
    api.post('/a').subscribe();
    api.post('/b').subscribe();
    http.expectNone('/api/a');
    const csrf = http.expectOne('/api/auth/csrf');
    csrf.flush('');
    http.expectOne('/api/a').flush(null);
    http.expectOne('/api/b').flush(null);
  });

  it('écriture avec cookie XSRF : pas de détour par /auth/csrf', () => {
    document.cookie = 'XSRF-TOKEN=abc; path=/';
    api.put('/account/billing', {}).subscribe();
    http.expectNone('/api/auth/csrf');
    http.expectOne('/api/account/billing').flush({});
  });

  it('échec du GET csrf : l’écriture échoue, la suivante redemande le jeton', () => {
    let failure: unknown;
    api.post('/a').subscribe({ error: (e) => (failure = e) });
    http.expectOne('/api/auth/csrf').flush(null, { status: 0, statusText: '' });
    expect(failure).toBeInstanceOf(ApiError);
    api.post('/a').subscribe();
    http.expectOne('/api/auth/csrf').flush('');
    http.expectOne('/api/a').flush(null);
  });

  it('erreur HTTP → ApiError avec le code du problème', () => {
    let failure: ApiError | undefined;
    api.get('/account').subscribe({ error: (e) => (failure = e) });
    http
      .expectOne('/api/account')
      .flush({ code: 'MFA_REQUIRED', status: 401 }, { status: 401, statusText: 'Unauthorized' });
    expect(failure?.status).toBe(401);
    expect(failure?.code).toBe('MFA_REQUIRED');
  });

  it('pas de réponse après 30 s → TIMEOUT, sans nouvel essai', () => {
    vi.useFakeTimers();
    let failure: ApiError | undefined;
    api.get('/account').subscribe({ error: (e) => (failure = e) });
    const req = http.expectOne('/api/account');
    vi.advanceTimersByTime(API_TIMEOUT_MS + 1);
    expect(req.cancelled).toBe(true);
    expect(failure?.code).toBe('TIMEOUT');
    http.expectNone('/api/account');
  });
});
