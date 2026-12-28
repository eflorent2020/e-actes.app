import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink } from '@angular/router';
import { filter, map } from 'rxjs';

import { EaIcon } from './icon';

/** Une rubrique : son adresse, son libellé, son icône (`exact` : active seulement sur ce chemin exact). */
export interface RouteTab {
  path: string;
  label: string;
  icon: string;
  exact?: boolean;
}

/** L'onglet où mène une touche depuis l'onglet `i` sur `n` (null : la touche ne change pas d'onglet). */
export function tabIndexAfter(i: number, n: number, key: string): number | null {
  const to: Record<string, number> = {
    ArrowRight: (i + 1) % n,
    ArrowLeft: (i + n - 1) % n,
    Home: 0,
    End: n - 1,
  };
  return key in to ? to[key] : null;
}

/** L'onglet actif pour un chemin (sans requête ni fragment) : le plus long préfixe qui correspond. */
export function activeTabIndex(tabs: readonly RouteTab[], url: string): number {
  const path = url.split(/[?#]/)[0];
  let best = -1;
  tabs.forEach((tab, i) => {
    const hit = tab.exact
      ? path === tab.path
      : path === tab.path || path.startsWith(tab.path + '/');
    if (hit && (best < 0 || tab.path.length > tabs[best].path.length)) best = i;
  });
  return best;
}

/**
 * Les onglets d'une rubrique, liés au routeur (SPEC-00-socle.md §5, `ea-tabs`) : chaque onglet est un lien
 * (bouton retour, adresse partageable), présenté selon le motif ARIA des onglets — flèches gauche / droite,
 * Début, Fin, un seul onglet dans l'ordre de tabulation.
 */
@Component({
  selector: 'ea-route-tabs',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon],
  template: `
    <nav class="tabs" role="tablist" [attr.aria-label]="label()">
      @for (t of tabs(); track t.path; let i = $index) {
        <a
          class="tabs__tab"
          role="tab"
          [id]="'tab-' + i"
          [routerLink]="t.path"
          [attr.aria-selected]="active() === i"
          [attr.aria-current]="active() === i ? 'page' : null"
          [attr.tabindex]="active() === i || (active() < 0 && i === 0) ? 0 : -1"
          (keydown)="key($event, i)"
        >
          <ea-icon [name]="t.icon" [size]="16" /> {{ t.label }}
        </a>
      }
    </nav>
  `,
})
export class EaRouteTabs {
  readonly tabs = input.required<readonly RouteTab[]>();
  readonly label = input.required<string>();

  private readonly router = inject(Router);
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  protected readonly active = computed(() => activeTabIndex(this.tabs(), this.url()));

  protected key(event: KeyboardEvent, i: number): void {
    const next = tabIndexAfter(i, this.tabs().length, event.key);
    if (next === null) return;
    event.preventDefault();
    void this.router.navigateByUrl(this.tabs()[next].path);
    document.getElementById('tab-' + next)?.focus();
  }
}
