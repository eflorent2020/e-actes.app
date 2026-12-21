import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { SiteFooter } from './ui/site-footer';
import { SiteHeader } from './ui/site-header';

@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, SiteHeader, SiteFooter],
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      min-height: 100vh;
    }
    main {
      flex: 1 1 auto;
    }
  `,
  template: `
    <a class="skip-link" href="#contenu">Aller au contenu principal</a>
    <ea-site-header />
    <main id="contenu">
      <router-outlet />
    </main>
    <ea-site-footer />
  `,
})
export class App {}
