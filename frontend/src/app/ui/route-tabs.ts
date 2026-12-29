import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  PLATFORM_ID,
  computed,
  effect,
  inject,
  input,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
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
  /**
   * Pastille d'état, courte (« J-12 », « 2 ») ; `alert` : une icône d'attention à la place. `badgeLabel` : ce que
   * lisent les lecteurs d'écran et l'infobulle (« Essai : 12 jours restants », « à compléter »).
   */
  badge?: string | null;
  badgeLabel?: string | null;
  alert?: boolean;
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
          @if (t.alert) {
            <span class="tabs__alert" [attr.title]="t.badgeLabel">
              <ea-icon name="alert" [size]="15" />
              <span class="visually-hidden">{{ t.badgeLabel }}</span>
            </span>
          } @else if (t.badge) {
            <span class="tabs__badge" [attr.title]="t.badgeLabel">
              <span aria-hidden="true">{{ t.badge }}</span>
              <span class="visually-hidden">{{ t.badgeLabel ?? t.badge }}</span>
            </span>
          }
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
  private readonly host = inject(ElementRef<HTMLElement>);

  constructor() {
    // Mobile : les onglets défilent ; l'onglet actif est ramené au centre (SPEC-10-espace-client.md §1).
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    effect(() => {
      const i = this.active();
      if (i < 0) return;
      queueMicrotask(() =>
        (this.host.nativeElement as HTMLElement)
          .querySelector<HTMLElement>(`#tab-${i}`)
          ?.scrollIntoView?.({ inline: 'center', block: 'nearest' }),
      );
    });
  }

  protected key(event: KeyboardEvent, i: number): void {
    const next = tabIndexAfter(i, this.tabs().length, event.key);
    if (next === null) return;
    event.preventDefault();
    void this.router.navigateByUrl(this.tabs()[next].path);
    document.getElementById('tab-' + next)?.focus();
  }
}
