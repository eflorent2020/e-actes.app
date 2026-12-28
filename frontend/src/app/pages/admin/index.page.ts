import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { textStamp } from '../../auth/validators';
import { ROUTES } from '../../routes';
import { AdminSession } from '../../state/admin-session';
import { EaEmpty } from '../../ui/states';

export const routeMeta: RouteMeta = {
  title: 'Cockpit · Administration · alex-app.fr',
};

/**
 * Cockpit minimal du lot F1 : l'état de la session d'administration. La synthèse, les alertes et les tâches
 * (SPEC-20-administration.md) arrivent avec le lot F4.
 */
@Component({
  selector: 'ea-admin-cockpit',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaEmpty],
  template: `
    <h1 class="admin__title">Cockpit</h1>
    @if (status(); as s) {
      <p class="account-page__meta">
        <span>Second facteur actif</span>
        @if (s.verificationValidUntil) {
          <span>session vérifiée jusqu’au {{ stamp(s.verificationValidUntil) }}</span>
        }
        <span>
          {{ s.recoveryCodesRemaining }} code{{ s.recoveryCodesRemaining > 1 ? 's' : '' }} de
          secours restant{{ s.recoveryCodesRemaining > 1 ? 's' : '' }}
        </span>
      </p>
      @if (s.recoveryCodesRemaining <= 2) {
        <p class="field__hint">
          Il vous reste peu de codes de secours :
          <a [routerLink]="ROUTES.adminSecurite">générez-en de nouveaux</a>.
        </p>
      }
    }
    <ea-empty title="La console arrive section par section" icon="radar">
      <p>
        Utilisateurs, assistant IA, facturation et indicateurs sont en cours de construction ; ils
        apparaîtront dans le menu au fil des livraisons. D’ici là, ces opérations passent par l’API.
      </p>
    </ea-empty>
  `,
})
export default class AdminCockpitPage {
  protected readonly ROUTES = ROUTES;
  protected readonly status = inject(AdminSession).status;
  protected readonly stamp = textStamp;
}
