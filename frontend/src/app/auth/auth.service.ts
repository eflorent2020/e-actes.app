import { Injectable, PLATFORM_ID, inject, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Observable, catchError, of, tap } from 'rxjs';

import { AccountApi } from '../api/account.api';
import { AuthApi } from '../api/auth.api';
import type { Account, BillingProfile, BillingRequest } from './api';

/**
 * La session du site, côté client. Le cookie `__Host-alex_session` est HttpOnly : seul le
 * serveur le lit. Ici on ne garde que ce que l'API renvoie (GET /api/account) pour l'en-tête.
 * Les appels passent par les services de `src/app/api/` (CSRF, erreurs ApiError, délai).
 *
 * Pré-rendu : aucune requête côté serveur — la sonde de session ne part que dans le navigateur.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly authApi = inject(AuthApi);
  private readonly accountApi = inject(AccountApi);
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

  constructor() {
    if (isPlatformBrowser(this.platformId)) {
      if (this.hasSessionHint()) this.refresh().subscribe();
      else this.checked.set(true);
    }
  }

  /** Relit la session courante (GET /api/account) ; 401 ou réseau coupé → null, sans bruit. */
  refresh(): Observable<Account | null> {
    return this.accountApi.get().pipe(
      tap((account) => this.open(account)),
      catchError(() => {
        this.close();
        return of(null);
      }),
      tap(() => this.checked.set(true)),
    );
  }

  /**
   * POST /api/auth/login. Un administrateur avec second facteur reçoit `mfaRequired: true` : sa session reste
   * en attente (seuls /auth/otp/*, /auth/logout et GET /account répondent) tant que le code n'est pas passé.
   */
  login(email: string, password: string): Observable<Account> {
    return this.authApi.login({ email, password }).pipe(tap((a) => this.open(a)));
  }

  register(email: string, password: string, acceptTerms: true): Observable<unknown> {
    return this.authApi.register({ email, password, locale: 'fr', acceptTerms });
  }

  /** 202 quelle que soit l'adresse (anti-énumération) : le message ne doit jamais présumer. */
  forgotPassword(email: string): Observable<unknown> {
    return this.authApi.forgotPassword(email);
  }

  resetPassword(token: string, newPassword: string): Observable<void> {
    return this.authApi.resetPassword({ token, newPassword });
  }

  /** Consomme le lien de confirmation et ouvre la session (200 + Account). */
  verifyEmail(token: string): Observable<Account> {
    return this.authApi.verifyEmail(token).pipe(tap((a) => this.open(a)));
  }

  resendVerification(email: string): Observable<unknown> {
    return this.authApi.resendVerification(email);
  }

  /**
   * PUT /api/account/billing : le profil entier est écrit, le serveur répond la version normalisée
   * (chiffres sans séparateur) et le signal `account` est mis à jour avec.
   */
  saveBilling(body: BillingRequest): Observable<BillingProfile> {
    return this.accountApi.saveBilling(body).pipe(
      tap((billing) => {
        const current = this.account();
        if (current) this.account.set({ ...current, billing });
      }),
    );
  }

  /** Idempotent côté API ; même en cas d'échec réseau, la session locale est fermée. */
  logout(): Observable<void> {
    return this.authApi.logout().pipe(
      tap(() => this.close()),
      catchError(() => {
        this.close();
        return of(undefined);
      }),
    );
  }

  /** La session a disparu côté serveur (compte supprimé, 401) : on oublie l'utilisateur. */
  forget(): void {
    this.close();
  }

  private open(account: Account): void {
    this.account.set(account);
    this.setSessionHint(true);
  }

  private close(): void {
    this.account.set(null);
    this.setSessionHint(false);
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
}
