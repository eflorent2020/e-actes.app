import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { ROUTES } from '../../../routes';
import { EaEmpty } from '../../../ui/states';

export const routeMeta: RouteMeta = {
  title: 'Factures · Mon compte · alex-app.fr',
  meta: [{ name: 'description', content: 'Vos factures et avoirs alex-app.fr.' }],
};

/**
 * Écran d'attente honnête (IMPLEMENTATION-socle.md, phase 3) : la route existe pour que les liens des emails
 * aboutissent ; son contenu arrive avec le lot F2 / F3 (SPEC-10-espace-client.md). Aucun chiffre inventé.
 */
@Component({
  selector: 'ea-compte-factures',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaEmpty],
  template: `
    <ea-empty title="Vos factures arrivent sur cette page" icon="file">
      <p>
        Chaque facture vous est envoyée par email dès son émission. Leur liste et leur
        téléchargement seront disponibles ici prochainement.
      </p>
      <p>
        L’identité portée par vos factures se règle dans
        <a [routerLink]="ROUTES.compteProfil">votre profil</a>.
      </p>
    </ea-empty>
  `,
})
export default class FacturesPage {
  protected readonly ROUTES = ROUTES;
}
