import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { ROUTES } from '../../../routes';
import { AccountSummary } from '../../../state/account-summary';
import { EaNotice } from '../../../ui/states';
import { EaAiAlerts } from '../assistant/alerts';
import { aiAccessEnded } from '../assistant/assistant.logic';
import { EaAiConsumption } from '../assistant/consumption';

export const routeMeta: RouteMeta = {
  title: 'Assistant IA · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Votre assistant IA alex-app.fr : consommation, crédits, clés API et configuration de Copilot.',
    },
  ],
};

/**
 * Assistant IA (SPEC-10-espace-client.md §4), en sous-sections à ancres : consommation, crédits, clés, Copilot,
 * alertes. Sans l'offre IA : le mode « votre propre clé » et l'offre, jamais un écran vide.
 */
@Component({
  selector: 'ea-compte-assistant-ia',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaNotice, EaAiConsumption, EaAiAlerts],
  template: `
    @if (!summary.hasAi()) {
      <section class="settings-block" aria-labelledby="byok-title">
        <h2 id="byok-title">Votre propre clé</h2>
        @if (ended()) {
          <ea-notice>
            Votre accès à l’assistant IA alex-app.fr est terminé. Vos clés sont conservées mais
            refusées ; vos crédits achetés restent valables jusqu’à leur date d’expiration et
            redeviennent utilisables si vous reprenez l’offre IA.
          </ea-notice>
        }
        <p>
          Vous utilisez l’assistant avec <strong>votre propre clé</strong> (Anthropic, OpenAI…) :
          alex-app.fr ne facture rien et ne voit rien.
          <a [routerLink]="['/ressources', 'apportez-votre-ia']">Comment faire</a>.
        </p>
        <article class="offer">
          <h3>L’offre avec IA</h3>
          <p>
            20 € de crédits IA par mois, des modèles hébergés en Europe ou ailleurs (zone affichée),
            sans compte chez un fournisseur.
          </p>
          <a class="btn btn--primary btn--sm" [routerLink]="ROUTES.compteAbonnement">
            Voir l’offre avec IA
          </a>
        </article>
      </section>
    } @else {
      <nav class="anchors" aria-label="Sections de l’assistant IA">
        <a href="#consommation" (click)="go($event, 'consommation')">Consommation</a>
        <a href="#credits" (click)="go($event, 'credits')">Crédits</a>
        <a href="#cles" (click)="go($event, 'cles')">Clés API</a>
        <a href="#copilot" (click)="go($event, 'copilot')">Copilot</a>
        <a href="#alertes" (click)="go($event, 'alertes')">Alertes</a>
      </nav>

      <section class="settings-block" id="consommation" aria-labelledby="usage-title">
        <h2 id="usage-title">Consommation</h2>
        <ea-ai-consumption />
      </section>

      <section class="settings-block" id="alertes" aria-labelledby="alerts-title">
        <h2 id="alerts-title">Alertes</h2>
        <ea-ai-alerts />
      </section>
    }
  `,
})
export default class AssistantIaPage {
  protected readonly ROUTES = ROUTES;
  protected readonly summary = inject(AccountSummary);
  protected readonly ended = computed(() =>
    aiAccessEnded(this.summary.entitlements().value, this.summary.hasAi()),
  );

  /** Ancres internes : défilement doux sans changer de route (le fragment reste partageable). */
  protected go(event: Event, id: string): void {
    event.preventDefault();
    document.getElementById(id)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    history.replaceState(null, '', `#${id}`);
  }
}
