import { ChangeDetectionStrategy, Component } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

export const routeMeta: RouteMeta = {
  title: 'e-actes.app',
};

@Component({
  selector: 'ea-home',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    main {
      min-height: 100vh;
      display: grid;
      place-content: center;
      text-align: center;
      padding: 1rem;
    }
    p {
      color: var(--ink-2);
    }
  `,
  template: `
    <main>
      <h1>e-actes.app</h1>
      <p>Bientôt disponible.</p>
    </main>
  `,
})
export default class HomePage {}
