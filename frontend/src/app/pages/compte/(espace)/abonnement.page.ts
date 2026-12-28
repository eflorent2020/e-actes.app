import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { ROUTES } from '../../../routes';
import { EaEmpty } from '../../../ui/states';

export const routeMeta: RouteMeta = {
  title: 'Abonnement · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Votre offre alex-app.fr, l’essai et le changement de niveau.',
    },
  ],
};

/**
 * Écran d'attente honnête (IMPLEMENTATION-socle.md, phase 3) : la route existe pour que les liens des emails
 * aboutissent ; son contenu arrive avec le lot F2 / F3 (SPEC-10-espace-client.md). Aucun chiffre inventé.
 */
@Component({
  selector: 'ea-compte-abonnement',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaEmpty],
  template: `
    <ea-empty title="Les abonnements arrivent sur cette page" icon="calendar">
      <p>
        Votre offre, l’essai gratuit et le changement de niveau seront gérés ici. En attendant,
        chaque événement de votre abonnement vous est confirmé par email.
      </p>
      <p>
        <a [routerLink]="ROUTES.compteAchats">Vos achats</a> ·
        <a [routerLink]="ROUTES.compteFactures">Vos factures</a> ·
        <a [routerLink]="ROUTES.offres">Les offres</a>
      </p>
    </ea-empty>
  `,
})
export default class AbonnementPage {
  protected readonly ROUTES = ROUTES;
}
