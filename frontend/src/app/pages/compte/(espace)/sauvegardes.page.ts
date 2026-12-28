import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { ROUTES } from '../../../routes';
import { AccountSummary } from '../../../state/account-summary';
import { EaBackupPanel } from '../../../ui/backup-panel';
import { EaDate } from '../../../ui/data/display';
import { EaNotice } from '../../../ui/states';

export const routeMeta: RouteMeta = {
  title: 'Sauvegardes · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'La sauvegarde chiffrée de votre coffre : état, postes, demandes à confirmer.',
    },
  ],
};

/** La sauvegarde chiffrée (liens des courriels BACKUP_*). */
@Component({
  selector: 'ea-compte-sauvegardes',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaBackupPanel, EaNotice, EaDate, RouterLink],
  template: `
    @if (purgeAfter(); as date) {
      <ea-notice>
        Votre abonnement est terminé : vos sauvegardes seront effacées le
        <strong><ea-date [value]="date" mode="short" /></strong>.
        <a [routerLink]="ROUTES.compteAbonnement">Me réabonner</a> les conserve.
      </ea-notice>
    }
    <p class="field__hint">
      Votre offre comprend 10 Go de sauvegarde chiffrée. À la fin de l’abonnement, les sauvegardes
      sont conservées 30 jours, puis effacées.
    </p>
    <ea-backup-panel />
  `,
})
export default class SauvegardesPage {
  protected readonly ROUTES = ROUTES;
  private readonly summary = inject(AccountSummary);
  protected readonly purgeAfter = computed(() => this.summary.backup().value?.purgeAfter ?? null);
}
