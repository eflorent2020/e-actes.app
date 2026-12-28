import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { ROUTES } from '../routes';

/**
 * Page de vente (SPEC-10-espace-client.md) — écran d'attente tant que les souscriptions ne sont pas ouvertes :
 * la route existe pour les liens des emails (fin d'abonnement, rétention des sauvegardes). Noindex jusqu'à la
 * vraie page (catalogue public GET /billing/catalog, lot F2), pour ne pas indexer une page vide.
 */
export const routeMeta: RouteMeta = {
  title: 'Offres · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Les offres alex-app.fr pour les cabinets d’avocats : bientôt disponibles en ligne.',
    },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

@Component({
  selector: 'ea-offres',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, PageHero, EaIcon],
  template: `
    <ea-page-hero eyebrow="Offres">
      <span heading>Les offres arrivent <em>très bientôt</em></span>
      <span lede>
        La souscription en ligne, avec essai gratuit, ouvre prochainement. Votre compte et vos
        dossiers restent accessibles : rien n’est perdu en attendant.
      </span>
    </ea-page-hero>
    <section class="section section--tight">
      <div class="wrap wrap--narrow">
        <p>
          <a class="btn btn--primary" [routerLink]="ROUTES.compte">
            <ea-icon name="arrow-right" [size]="17" /> Mon compte
          </a>
          &nbsp;
          <a class="btn btn--secondary" [routerLink]="ROUTES.demarrer">Démarrer avec alex-app.fr</a>
        </p>
      </div>
    </section>
  `,
})
export default class OffresPage {
  protected readonly ROUTES = ROUTES;
}
