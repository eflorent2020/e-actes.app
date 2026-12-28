import { ChangeDetectionStrategy, Component, input, signal } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

import type { AdminNavGroup } from '../pages/admin/nav';
import { EaIcon } from './icon';
import { EaStepUpBanner } from './stepup-banner';

/**
 * Le gabarit de la console d'administration (SPEC-00-socle.md §5, `ea-app-shell` variante admin) : barre latérale
 * de sections, qui devient un tiroir sous 900 px ; zone d'alertes (`[alerts]`), puis l'écran.
 */
@Component({
  selector: 'ea-admin-shell',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, RouterLinkActive, EaIcon, EaStepUpBanner],
  template: `
    <div class="admin" [class.admin--open]="drawer()">
      <button
        type="button"
        class="btn btn--secondary btn--sm admin__toggle"
        [attr.aria-expanded]="drawer()"
        aria-controls="admin-nav"
        (click)="drawer.set(!drawer())"
      >
        <ea-icon name="menu" [size]="16" /> Menu de l’administration
      </button>
      <nav id="admin-nav" class="admin__nav" aria-label="Administration">
        @for (group of nav(); track group.label) {
          <p class="admin__group">{{ group.label }}</p>
          <ul role="list">
            @for (item of group.items; track item.label) {
              <li>
                @if (item.ready && item.path) {
                  <a
                    class="admin__link"
                    [routerLink]="item.path"
                    routerLinkActive="is-active"
                    [routerLinkActiveOptions]="{ exact: true }"
                    ariaCurrentWhenActive="page"
                    (click)="drawer.set(false)"
                  >
                    <ea-icon [name]="item.icon" [size]="16" /> {{ item.label }}
                  </a>
                } @else {
                  <span class="admin__link admin__link--soon" aria-disabled="true">
                    <ea-icon [name]="item.icon" [size]="16" /> {{ item.label }}
                    <span class="admin__soon">à venir</span>
                  </span>
                }
              </li>
            }
          </ul>
        }
      </nav>
      <div class="admin__main">
        <div class="app-shell__alerts">
          <ea-stepup-banner />
          <ng-content select="[alerts]" />
        </div>
        <ng-content />
      </div>
    </div>
  `,
})
export class EaAdminShell {
  readonly nav = input.required<readonly AdminNavGroup[]>();
  protected readonly drawer = signal(false);
}
