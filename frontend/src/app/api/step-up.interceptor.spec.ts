import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { StepUp } from '../state/step-up';
import { needsStepUp, stepUpInterceptor } from './step-up.interceptor';

const STEP_UP = { code: 'STEP_UP_REQUIRED', status: 403 };

describe('needsStepUp', () => {
  it('403 STEP_UP_REQUIRED sur une action → oui', () => {
    expect(needsStepUp('/api/admin/users/1/roles', 403, STEP_UP)).toBe(true);
    expect(needsStepUp('/api/auth/otp/recovery-codes', 403, STEP_UP)).toBe(true);
  });

  it('jamais pour les appels du facteur lui-même, ni pour un autre refus', () => {
    expect(needsStepUp('/api/auth/otp/step-up', 403, STEP_UP)).toBe(false);
    expect(needsStepUp('/api/auth/otp/verify?x=1', 403, STEP_UP)).toBe(false);
    expect(needsStepUp('/api/admin/users', 403, { code: 'FORBIDDEN' })).toBe(false);
    expect(needsStepUp('/api/admin/users', 401, STEP_UP)).toBe(false);
  });
});

describe('stepUpInterceptor', () => {
  let http: HttpTestingController;
  let client: HttpClient;
  let stepUp: StepUp;

  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=t; path=/'; // pas de détour par /auth/csrf avant POST step-up
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([stepUpInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    client = TestBed.inject(HttpClient);
    stepUp = TestBed.inject(StepUp);
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
  });

  it('code juste : la requête est rejouée une fois, sans second clic', () => {
    let result: unknown;
    client.put('/api/admin/x', { a: 1 }).subscribe((r) => (result = r));
    http.expectOne('/api/admin/x').flush(STEP_UP, { status: 403, statusText: 'Forbidden' });
    expect(stepUp.prompt()).not.toBeNull();

    stepUp.verify({ code: '123456' }).subscribe();
    http.expectOne('/api/auth/otp/step-up').flush({ validUntil: '2026-12-28T18:05:00Z' });

    const replay = http.expectOne('/api/admin/x');
    expect(replay.request.body).toEqual({ a: 1 });
    replay.flush({ ok: true });
    expect(result).toEqual({ ok: true });
    expect(stepUp.prompt()).toBeNull();
    expect(stepUp.validUntil()).toBe('2026-12-28T18:05:00Z');
  });

  it('deux requêtes ⚿ concurrentes : un seul dialogue, toutes deux rejouées', () => {
    client.post('/api/admin/a', {}).subscribe();
    client.post('/api/admin/b', {}).subscribe();
    http.expectOne('/api/admin/a').flush(STEP_UP, { status: 403, statusText: 'Forbidden' });
    http.expectOne('/api/admin/b').flush(STEP_UP, { status: 403, statusText: 'Forbidden' });

    stepUp.verify({ code: '123456' }).subscribe();
    http.expectOne('/api/auth/otp/step-up').flush({ validUntil: 'x' });
    http.expectOne('/api/admin/a').flush({});
    http.expectOne('/api/admin/b').flush({});
  });

  it('annulation : l’erreur d’origine remonte, rien n’est rejoué', () => {
    let status = 0;
    client.delete('/api/admin/x').subscribe({ error: (e) => (status = e.status) });
    http.expectOne('/api/admin/x').flush(STEP_UP, { status: 403, statusText: 'Forbidden' });
    stepUp.cancel();
    expect(status).toBe(403);
    expect(stepUp.prompt()).toBeNull();
    http.expectNone('/api/admin/x');
  });

  it('code faux : le dialogue reste ouvert, la requête attend', () => {
    let failed = false;
    client.post('/api/admin/x', {}).subscribe({ error: () => (failed = true) });
    http.expectOne('/api/admin/x').flush(STEP_UP, { status: 403, statusText: 'Forbidden' });
    stepUp.verify({ code: '000000' }).subscribe({ error: () => undefined });
    http
      .expectOne('/api/auth/otp/step-up')
      .flush({ code: 'INVALID_OTP' }, { status: 400, statusText: 'Bad Request' });
    expect(stepUp.prompt()).not.toBeNull();
    http.expectNone('/api/admin/x');
    stepUp.cancel();
    expect(failed).toBe(true);
  });
});
