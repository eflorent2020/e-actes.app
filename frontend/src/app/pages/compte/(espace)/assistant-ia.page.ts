import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { ROUTES } from '../../../routes';
import { EaEmpty } from '../../../ui/states';

export const routeMeta: RouteMeta = {
  title: 'Assistant IA · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Votre assistant IA alex-app.fr : consommation, crédits et clés API.',
    },
  ],
};

/**
 * Écran d'attente honnête (IMPLEMENTATION-socle.md, phase 3) : la route existe pour que les liens des emails
 * aboutissent ; son contenu arrive avec le lot F2 / F3 (SPEC-10-espace-client.md). Aucun chiffre inventé.
 */
@Component({
  selector: 'ea-compte-assistant-ia',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaEmpty],
  template: `
    <ea-empty title="Votre assistant IA arrive sur cette page" icon="spark">
      <p>
        La consommation, les crédits, les clés API et la configuration de Copilot seront gérés ici.
        Les alertes de budget et de crédits vous sont envoyées par email.
      </p>
      <p><a [routerLink]="ROUTES.assistant">Découvrir le workflow assistant IA</a></p>
    </ea-empty>
  `,
})
export default class AssistantIaPage {
  protected readonly ROUTES = ROUTES;
}
