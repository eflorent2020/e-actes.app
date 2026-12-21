import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

export const routeMeta: RouteMeta = {
  title: 'Page introuvable — e-actes.app',
  meta: [{ name: 'robots', content: 'noindex, follow' }],
};

/** Pre-rendered at /404; the container's Caddy serves it (status 404) for every unknown path. */
@Component({
  selector: 'ea-not-found',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  styles: `
    main {
      min-height: 100vh;
      display: grid;
      place-content: center;
      text-align: center;
      padding: 1rem;
    }
  `,
  template: `
    <main>
      <h1>Cette page n’existe pas.</h1>
      <p><a routerLink="/">Retour à l’accueil</a></p>
    </main>
  `,
})
export default class NotFoundPage {}
