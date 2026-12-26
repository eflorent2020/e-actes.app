import { HttpClient } from '@angular/common/http';
import { Injectable, PLATFORM_ID, inject, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Observable, catchError, of, shareReplay, switchMap, tap, throwError } from 'rxjs';

import type {
  Account,
  AccountBackup,
  Device,
  AuthorizationPreview,
  AuthorizationRequest,
  AuthorizeBody,
  BillingProfile,
  BillingRequest,
  LoginRequest,
  RegisterRequest,
  ResetPasswordRequest,
} from './api';

/**
 * La session du site, côté client. Le cookie `__Host-alex_session` est HttpOnly : seul le
 * serveur le lit. Ici on ne garde que ce que l'API renvoie (GET /api/account) pour l'en-tête.
 *
 * CSRF : Angular HttpClient recopie nativement le cookie `XSRF-TOKEN` dans `X-XSRF-TOKEN`
 * (withXsrfConfiguration par défaut, exactement ce qu'attend Spring Security). Avant le premier
 * POST, si le cookie est absent, on le demande : GET /api/auth/csrf (openapi.yaml, DESIGN.md).
 *
 * Pré-rendu : aucune requête côté serveur — la sonde de session ne part que dans le navigateur.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly platformId = inject(PLATFORM_ID);

  /** L'utilisateur connecté, ou null. Mis à jour par login, verify-email, logout et la sonde. */
  readonly account = signal<Account | null>(null);
  /** true une fois la sonde initiale terminée (succès ou 401). */
  readonly checked = signal(false);

  /**
   * Indice de session côté client (le cookie est HttpOnly, illisible). Sans indice, le visiteur
   * est anonyme : on n'émet pas GET /api/account — un 401 par page vue polluait la console
   * (Lighthouse best-practices) et coûtait une requête pour rien. L'indice est posé à la
   * connexion, effacé à la déconnexion ou sur 401.
   */
  private static readonly SESSION_HINT = 'alex-session';

  private csrf$: Observable<string> | null = null;

  constructor() {
    if (isPlatformBrowser(this.platformId)) {
      if (this.hasSessionHint()) this.refresh().subscribe();
      else this.checked.set(true);
    }
  }

  /** Relit la session courante (GET /api/account) ; 401 ou réseau coupé → null, sans bruit. */
  refresh(): Observable<Account | null> {
    return this.http.get<Account>('/api/account').pipe(
      tap((account) => {
        this.account.set(account);
        this.setSessionHint(true);
      }),
      catchError(() => {
        this.account.set(null);
        this.setSessionHint(false);
        return of(null);
      }),
      tap(() => this.checked.set(true)),
    );
  }

  login(email: string, password: string): Observable<Account> {
    const body: LoginRequest = { email, password };
    return this.post<Account>('/api/auth/login', body).pipe(
      tap((a) => {
        this.account.set(a);
        this.setSessionHint(true);
      }),
    );
  }

  register(email: string, password: string, acceptTerms: true): Observable<unknown> {
    const body: RegisterRequest = { email, password, locale: 'fr', acceptTerms };
    return this.post('/api/auth/register', body);
  }

  /** 202 quelle que soit l'adresse (anti-énumération) : le message ne doit jamais présumer. */
  forgotPassword(email: string): Observable<unknown> {
    return this.post('/api/auth/password/forgot', { email });
  }

  resetPassword(token: string, newPassword: string): Observable<void> {
    const body: ResetPasswordRequest = { token, newPassword };
    return this.post<void>('/api/auth/password/reset', body);
  }

  /** Consomme le lien de confirmation et ouvre la session (200 + Account). */
  verifyEmail(token: string): Observable<Account> {
    return this.post<Account>('/api/auth/verify-email', { token }).pipe(
      tap((a) => {
        this.account.set(a);
        this.setSessionHint(true);
      }),
    );
  }

  resendVerification(email: string): Observable<unknown> {
    return this.post('/api/auth/verify-email/resend', { email });
  }

  /**
   * PUT /api/account/billing : le profil entier est écrit, le serveur répond la version normalisée
   * (chiffres sans séparateur) et le signal `account` est mis à jour avec.
   */
  saveBilling(body: BillingRequest): Observable<BillingProfile> {
    return this.csrf().pipe(
      switchMap(() => this.http.put<BillingProfile>('/api/account/billing', body)),
      tap((billing) => {
        const current = this.account();
        if (current) this.account.set({ ...current, billing });
      }),
    );
  }

  /** Les apps de bureau reliées au compte. */
  devices(): Observable<Device[]> {
    return this.http.get<Device[]>('/api/account/devices');
  }

  /**
   * Retire un appareil : effet immédiat ; `wipe` demande aussi l'effacement du coffre sur cet appareil s'il se
   * reconnecte (au mieux).
   */
  revokeDevice(id: string, wipe: boolean): Observable<void> {
    return this.csrf().pipe(
      switchMap(() =>
        this.http.delete<void>(`/api/account/devices/${encodeURIComponent(id)}`, {
          params: { wipe },
        }),
      ),
    );
  }

  /** La sauvegarde chiffrée : demandes à confirmer, quarantaine. */
  backup(): Observable<AccountBackup> {
    return this.http.get<AccountBackup>('/api/account/backup');
  }

  /** Confirmer (`confirm`) ou refuser (`cancel`) un remplacement ou une suppression du miroir demandé depuis un poste. */
  decideBackupRequest(id: string, decision: 'confirm' | 'cancel'): Observable<void> {
    const path = decision === 'confirm' ? id : `${id}:cancel`;
    return this.post<void>(`/api/account/backup/confirmations/${encodeURIComponent(path)}`, {});
  }

  /** Quarantaine : confirmer la destruction, ou demander l'état d'avant (rétabli par le prochain poste en ligne). */
  decideQuarantine(n: number, decision: 'confirm' | 'restore'): Observable<void> {
    return this.post<void>(`/api/account/backup/quarantine/${n}:${decision}`, {});
  }

  /** Écran de consentement de l'app de bureau : la demande est-elle valide, que demande-t-elle ? */
  checkAuthorization(request: AuthorizationRequest): Observable<AuthorizationPreview> {
    return this.post<AuthorizationPreview>('/api/oauth/authorize/check', request);
  }

  /** La décision : l'URL de retour vers l'app (127.0.0.1, avec le code ou error=access_denied). */
  authorize(body: AuthorizeBody): Observable<{ redirectTo: string }> {
    return this.post<{ redirectTo: string }>('/api/oauth/authorize', body);
  }

  /** Idempotent côté API ; même en cas d'échec réseau, la session locale est fermée. */
  logout(): Observable<void> {
    return this.post<void>('/api/auth/logout', {}).pipe(
      tap(() => {
        this.account.set(null);
        this.setSessionHint(false);
      }),
      catchError(() => {
        this.account.set(null);
        this.setSessionHint(false);
        return of(undefined);
      }),
    );
  }

  private hasSessionHint(): boolean {
    try {
      return localStorage.getItem(AuthService.SESSION_HINT) === '1';
    } catch {
      return false;
    }
  }

  private setSessionHint(on: boolean): void {
    try {
      if (on) localStorage.setItem(AuthService.SESSION_HINT, '1');
      else localStorage.removeItem(AuthService.SESSION_HINT);
    } catch {
      /* stockage indisponible (navigation privée stricte) : la sonde repartira au prochain login */
    }
  }

  private post<T>(url: string, body: unknown): Observable<T> {
    return this.csrf().pipe(switchMap(() => this.http.post<T>(url, body)));
  }

  /** Le cookie XSRF-TOKEN, demandé une seule fois s'il manque (tout POST en a besoin). */
  private csrf(): Observable<string> {
    if (!isPlatformBrowser(this.platformId) || this.hasXsrfCookie()) return of('');
    this.csrf$ ??= this.http.get('/api/auth/csrf', { responseType: 'text' }).pipe(
      catchError((err) => {
        this.csrf$ = null;
        return throwError(() => err);
      }),
      shareReplay(1),
    );
    return this.csrf$;
  }

  private hasXsrfCookie(): boolean {
    return document.cookie.split(';').some((cookie) => cookie.trim().startsWith('XSRF-TOKEN='));
  }
}
