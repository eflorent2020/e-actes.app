import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { ROUTES } from '../routes';

export const routeMeta: RouteMeta = {
  title: 'Page introuvable · e-actes.app',
  meta: [{ name: 'robots', content: 'noindex, follow' }],
};

/** Pre-rendered at /404; the container's Caddy serves it (status 404) for every unknown path. */
@Component({
  selector: 'ea-not-found',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon],
  template: `
    <section class="hero" style="min-height: 60vh">
      <div class="wrap" style="grid-template-columns: minmax(0, 1fr)">
        <div class="section__head">
          <p class="eyebrow">Erreur 404</p>
          <h1>Cette pièce <em>n’est pas au dossier.</em></h1>
          <p class="lede">La page demandée n’existe pas, ou plus.</p>
          <p class="cluster" style="margin-top: 1rem">
            <a class="btn btn--primary" [routerLink]="ROUTES.accueil">
              <ea-icon name="arrow-left" [size]="16" /> Retour à l’accueil
            </a>
            <a class="btn btn--secondary" [routerLink]="ROUTES.securite">Sécurité et secret</a>
          </p>
        </div>
      </div>
    </section>
  `,
})
export default class NotFoundPage {
  protected readonly ROUTES = ROUTES;
}
