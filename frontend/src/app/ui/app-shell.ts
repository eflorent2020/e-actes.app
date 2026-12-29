import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { EaRouteTabs, type RouteTab } from './route-tabs';

/**
 * Le gabarit d'un espace connecté (SPEC-00-socle.md §5, `ea-app-shell`) : titre, ligne d'informations
 * (contenu projeté `[meta]`), onglets liés au routeur, zone d'alertes (`[alerts]`), puis l'écran.
 * Variante client : onglets, sur la largeur du site (8 rubriques tiennent sur une ligne). La variante administration (barre latérale) vient avec /admin.
 */
@Component({
  selector: 'ea-app-shell',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaRouteTabs],
  template: `
    <section class="section section--tight account-page">
      <div class="wrap">
        <header class="app-shell__head">
          <h1 class="account-page__title">{{ title() }}</h1>
          <ng-content select="[meta]" />
        </header>
        @if (tabs().length) {
          <ea-route-tabs [tabs]="tabs()" [label]="tabsLabel()" />
        }
        <div class="app-shell__alerts"><ng-content select="[alerts]" /></div>
        <ng-content />
      </div>
    </section>
  `,
})
export class EaAppShell {
  readonly title = input.required<string>();
  readonly tabs = input<readonly RouteTab[]>([]);
  readonly tabsLabel = input('Rubriques');
}
