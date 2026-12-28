import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { AuthService } from '../../../auth/auth.service';
import { ROUTES } from '../../../routes';
import { EaIcon } from '../../../ui/icon';

export const routeMeta: RouteMeta = {
  title: 'Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Votre compte alex-app.fr : identité de facturation, appareils reliés, sauvegarde chiffrée.',
    },
  ],
};

/**
 * Vue d'ensemble du compte (SPEC-00-socle.md §2.2) : une carte par rubrique, avec ce qui demande une action.
 * Le tableau de bord complet (offre, consommation, factures) arrive avec le lot F2.
 */
@Component({
  selector: 'ea-compte-vue',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon],
  template: `
    <ul class="overview" role="list">
      <li>
        <a class="overview__card" [routerLink]="ROUTES.compteProfil">
          <ea-icon name="file" [size]="20" />
          <span class="overview__title">Profil de facturation</span>
          @if (profileDone()) {
            <span class="overview__text">
              {{ auth.account()?.billing?.company }} — modifiable à tout moment.
            </span>
          } @else {
            <span class="overview__text overview__text--todo">
              À compléter : raison sociale, adresse et SIREN figurent sur vos factures.
            </span>
          }
        </a>
      </li>
      <li>
        <a class="overview__card" [routerLink]="ROUTES.compteAppareils">
          <ea-icon name="laptop" [size]="20" />
          <span class="overview__title">Appareils</span>
          <span class="overview__text">
            Les postes reliés à votre compte ; retirez sans attendre un poste perdu ou volé.
          </span>
        </a>
      </li>
      <li>
        <a class="overview__card" [routerLink]="ROUTES.compteSauvegardes">
          <ea-icon name="cloud" [size]="20" />
          <span class="overview__title">Sauvegardes</span>
          <span class="overview__text">
            L’état de la sauvegarde chiffrée et les demandes à confirmer.
          </span>
        </a>
      </li>
    </ul>
  `,
})
export default class CompteVuePage {
  protected readonly ROUTES = ROUTES;
  protected readonly auth = inject(AuthService);
  protected readonly profileDone = computed(() => !!this.auth.account()?.billing);
}
