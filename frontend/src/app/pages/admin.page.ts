import {
  ChangeDetectionStrategy,
  Component,
  PLATFORM_ID,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterOutlet } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';
import { filter, map } from 'rxjs';

import { AuthService } from '../auth/auth.service';
import { authErrorMessage } from '../auth/auth-errors';
import { authGuard, loginUrlTree } from '../auth/guards';
import { ROUTES } from '../routes';
import { AdminSession } from '../state/admin-session';
import { EaAdminShell } from '../ui/admin-shell';
import { EaError, EaSkeleton } from '../ui/states';
import { ADMIN_NAV } from './admin/nav';

export const routeMeta: RouteMeta = {
  canActivate: [authGuard],
  meta: [{ name: 'robots', content: 'noindex, nofollow' }],
};

/**
 * Le gabarit de l'administration (/admin et ses écrans, SPEC-00-socle.md §2.3, §4.1). Côté interface seulement :
 * le serveur refuse de toute façon `/api/admin/**` sans rôle ADMIN ni second facteur vérifié. Ici on évite un
 * écran vide : connexion si besoin, page 403 sobre sans le rôle, inscription du facteur s'il manque.
 */
@Component({
  selector: 'ea-admin-layout',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, RouterLink, EaAdminShell, EaSkeleton, EaError],
  template: `
    @if (state() === 'forbidden') {
      <section class="section section--tight">
        <div class="wrap wrap--narrow">
          <h1 class="admin__title">Accès réservé</h1>
          <p>Cette partie du site est réservée aux administrateurs d’alex-app.fr.</p>
          <p><a [routerLink]="ROUTES.compte">Retour à mon compte</a></p>
        </div>
      </section>
    } @else {
      <ea-admin-shell [nav]="nav">
        @switch (state()) {
          @case ('ready') {
            <router-outlet />
          }
          @case ('error') {
            <ea-error [message]="error() ?? ''" (retry)="loadStatus()" />
          }
          @default {
            <ea-skeleton [lines]="5" label="Vérification de votre accès…" />
          }
        }
      </ea-admin-shell>
    }
  `,
})
export default class AdminLayout {
  protected readonly ROUTES = ROUTES;
  protected readonly nav = ADMIN_NAV;

  private readonly auth = inject(AuthService);
  private readonly session = inject(AdminSession);
  private readonly router = inject(Router);
  protected readonly error = signal<string | null>(null);

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );

  /** Ce que la console peut afficher maintenant. */
  protected readonly state = computed(() => {
    const account = this.auth.account();
    if (!this.auth.checked() || !account || this.auth.mfaPending()) return 'checking';
    if (!account.roles.includes('ADMIN')) return 'forbidden';
    if (this.error()) return 'error';
    const status = this.session.status();
    if (!status) return 'checking';
    // Sans facteur, seule l'inscription est accessible (le serveur répond 403 MFA_ENROLLMENT_REQUIRED au reste).
    if (!status.enrolled && !this.url().startsWith(ROUTES.adminSecurite)) return 'checking';
    return 'ready';
  });

  constructor() {
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    effect(() => {
      const account = this.auth.account();
      if (!this.auth.checked()) return;
      if (!account || this.auth.mfaPending()) {
        void this.router.navigateByUrl(loginUrlTree(this.router, this.router.url), {
          replaceUrl: true,
        });
      } else if (account.roles.includes('ADMIN')) {
        untracked(() => this.loadStatus());
      }
    });
    effect(() => {
      const status = this.session.status();
      if (status && !status.enrolled && !this.url().startsWith(ROUTES.adminSecurite)) {
        void this.router.navigateByUrl(ROUTES.adminSecurite, { replaceUrl: true });
      }
    });
  }

  protected loadStatus(): void {
    this.error.set(null);
    this.session.load().subscribe({ error: (err) => this.error.set(authErrorMessage(err)) });
  }
}
