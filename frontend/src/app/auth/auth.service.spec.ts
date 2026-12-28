import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AuthService } from './auth.service';
import type { Account } from './api';

describe('AuthService — sonde de session', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
    localStorage.clear();
  });

  it('visiteur anonyme : aucune requête /api/account, checked immédiat', () => {
    const auth = TestBed.inject(AuthService);
    http.expectNone('/api/account');
    expect(auth.checked()).toBe(true);
    expect(auth.account()).toBeNull();
  });

  it('indice de session présent : sonde GET /api/account et account rempli', () => {
    localStorage.setItem('alex-session', '1');
    const auth = TestBed.inject(AuthService);
    const req = http.expectOne('/api/account');
    req.flush({ email: 'avocat@cabinet.fr', roles: ['USER'] } as unknown as Account);
    http.expectNone('/api/auth/otp/status');
    expect(auth.account()).not.toBeNull();
    expect(auth.checked()).toBe(true);
  });

  it('401 : account null et indice effacé (plus de sonde aux pages suivantes)', () => {
    localStorage.setItem('alex-session', '1');
    const auth = TestBed.inject(AuthService);
    http.expectOne('/api/account').flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(auth.account()).toBeNull();
    expect(auth.checked()).toBe(true);
    expect(localStorage.getItem('alex-session')).toBeNull();
  });

  it('admin dont la session attend son code : mfaPending, sans quitter la session', () => {
    localStorage.setItem('alex-session', '1');
    const auth = TestBed.inject(AuthService);
    http.expectOne('/api/account').flush({ email: 'a@b.fr', roles: ['USER', 'ADMIN'] });
    expect(auth.checked()).toBe(false);
    http.expectOne('/api/auth/otp/status').flush({
      required: true,
      enrolled: true,
      pendingEnrollment: false,
      sessionVerified: false,
      recoveryCodesRemaining: 10,
    });
    expect(auth.account()).not.toBeNull();
    expect(auth.mfaPending()).toBe(true);
    expect(auth.checked()).toBe(true);
  });

  it('admin sans facteur : pas en attente (l’espace client reste ouvert)', () => {
    localStorage.setItem('alex-session', '1');
    const auth = TestBed.inject(AuthService);
    http.expectOne('/api/account').flush({ email: 'a@b.fr', roles: ['USER', 'ADMIN'] });
    http.expectOne('/api/auth/otp/status').flush({
      required: true,
      enrolled: false,
      pendingEnrollment: false,
      sessionVerified: false,
      recoveryCodesRemaining: 0,
    });
    expect(auth.mfaPending()).toBe(false);
  });
});
