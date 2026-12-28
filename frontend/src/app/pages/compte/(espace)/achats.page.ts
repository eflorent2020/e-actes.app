import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { ROUTES } from '../../../routes';
import { EaEmpty } from '../../../ui/states';

export const routeMeta: RouteMeta = {
  title: 'Achats · Mon compte · alex-app.fr',
  meta: [{ name: 'description', content: 'Vos achats ponctuels sur alex-app.fr (recharges).' }],
};

/**
 * Écran d'attente honnête (IMPLEMENTATION-socle.md, phase 3) : la route existe pour que les liens des emails
 * aboutissent ; son contenu arrive avec le lot F2 / F3 (SPEC-10-espace-client.md). Aucun chiffre inventé.
 */
@Component({
  selector: 'ea-compte-achats',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaEmpty],
  template: `
    @if (commande()) {
      <ea-empty title="Paiement en cours de confirmation" icon="clock">
        <p>
          Merci. Nous vous écrivons dès que le prestataire de paiement a confirmé votre commande ;
          la facture apparaîtra alors dans <a [routerLink]="ROUTES.compteFactures">vos factures</a>.
        </p>
      </ea-empty>
    } @else {
      <ea-empty title="Le détail de vos achats arrive sur cette page" icon="tag">
        <p>
          Chaque commande vous est confirmée par email, avec sa facture. Le suivi des commandes et
          des recharges sera disponible ici prochainement.
        </p>
      </ea-empty>
    }
  `,
})
export default class AchatsPage {
  protected readonly ROUTES = ROUTES;
  /** ?commande=<id> : le retour du prestataire de paiement après un achat. */
  readonly commande = input<string>('');
}
