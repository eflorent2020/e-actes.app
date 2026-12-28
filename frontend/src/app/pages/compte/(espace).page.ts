import { ChangeDetectionStrategy, Component, PLATFORM_ID, effect, inject } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { ActivatedRoute, Router, RouterLink, RouterOutlet } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { AuthService } from '../../auth/auth.service';
import { authGuard, loginUrlTree } from '../../auth/guards';
import { textStamp } from '../../auth/validators';
import { ROUTES } from '../../routes';
import { EaAppShell } from '../../ui/app-shell';
import { EaIcon } from '../../ui/icon';
import { EaSkeleton } from '../../ui/states';
import { ACCOUNT_TABS, legacyFragmentRoute } from './tabs';

export const routeMeta: RouteMeta = {
  canActivate: [authGuard],
  meta: [{ name: 'robots', content: 'noindex, follow' }],
};

/**
 * Le gabarit de l'espace client (/compte et ses rubriques, SPEC-00-socle.md §2.2) : en-tête du compte, onglets,
 * puis la rubrique. Pré-rendu : l'état « vérification de session », sans aucune donnée du compte. Une fois la
 * sonde de session revenue : la rubrique, ou la connexion qui ramènera ici.
 */
@Component({
  selector: 'ea-compte-espace',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, RouterLink, EaAppShell, EaIcon, EaSkeleton],
  template: `
    <ea-app-shell title="Mon compte" [tabs]="tabs" tabsLabel="Rubriques du compte">
      <p meta class="account-page__meta">
        @if (auth.account(); as account) {
          <span><ea-icon name="mail" [size]="14" /> {{ account.email }}</span>
          @if (account.emailVerified) {
            <span><ea-icon name="check" [size]="14" /> adresse confirmée</span>
          } @else {
            <span>
              <ea-icon name="alert" [size]="14" /> adresse non confirmée —
              <a [routerLink]="ROUTES.connexion">ouvrez l’email de bienvenue</a>
            </span>
          }
          <span><ea-icon name="clock" [size]="14" /> créé le {{ stamp(account.createdAt) }}</span>
        }
      </p>
      @if (auth.account()) {
        <router-outlet />
      } @else {
        <ea-skeleton [lines]="4" label="Vérification de votre session…" />
      }
    </ea-app-shell>
  `,
})
export default class CompteEspaceLayout {
  protected readonly ROUTES = ROUTES;
  protected readonly tabs = ACCOUNT_TABS;
  protected readonly auth = inject(AuthService);
  protected readonly stamp = textStamp;

  private readonly router = inject(Router);

  constructor() {
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    // Anciens liens /compte#appareils (courriels, plugin) : la rubrique a désormais sa route.
    const legacy = legacyFragmentRoute(inject(ActivatedRoute).snapshot.fragment);
    if (legacy) void this.router.navigateByUrl(legacy, { replaceUrl: true });
    // La sonde conclut à l'absence de session (ou la session expire) : connexion, puis retour ici.
    effect(() => {
      if (this.auth.checked() && !this.auth.account()) {
        void this.router.navigateByUrl(loginUrlTree(this.router, this.router.url), {
          replaceUrl: true,
        });
      }
    });
  }
}
