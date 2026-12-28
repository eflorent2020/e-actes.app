import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { map } from 'rxjs';

import { type Filters, PERIODS, type PeriodId, filtersFromQuery, filtersToQuery } from './filters';

/** Une option de statut proposée par l'écran. */
export interface StatusOption {
  value: string;
  label: string;
}

/**
 * La barre de filtres (SPEC-00-socle.md §5, `ea-filter-bar`) : période (préréglages ou bornes), statut,
 * recherche. L'état vit dans l'URL : l'écran lit `filters` (ou `filtersFromQuery`) et recharge ses données.
 */
@Component({
  selector: 'ea-filter-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form class="filter-bar" role="search" (submit)="$event.preventDefault()">
      @if (withPeriod()) {
        <label class="filter-bar__field">
          <span>Période</span>
          <select class="input" (change)="setPeriod($any($event.target).value)">
            @for (p of periods; track p.id) {
              <option [value]="p.id" [selected]="p.id === filters().period">{{ p.label }}</option>
            }
          </select>
        </label>
        @if (filters().period === 'perso') {
          <label class="filter-bar__field">
            <span>Du</span>
            <input
              class="input"
              type="date"
              [value]="filters().from"
              (change)="setBound('du', $any($event.target).value)"
            />
          </label>
          <label class="filter-bar__field">
            <span>Au</span>
            <input
              class="input"
              type="date"
              [value]="filters().to"
              (change)="setBound('au', $any($event.target).value)"
            />
          </label>
        }
      }
      @if (statuses().length) {
        <label class="filter-bar__field">
          <span>Statut</span>
          <select class="input" (change)="patch({ statut: $any($event.target).value || null })">
            <option value="" [selected]="!filters().status">Tous</option>
            @for (s of statuses(); track s.value) {
              <option [value]="s.value" [selected]="s.value === filters().status">
                {{ s.label }}
              </option>
            }
          </select>
        </label>
      }
      @if (searchLabel(); as label) {
        <label class="filter-bar__field filter-bar__field--grow">
          <span>{{ label }}</span>
          <input
            class="input"
            type="search"
            [value]="filters().q"
            (change)="patch({ q: $any($event.target).value.trim() || null })"
          />
        </label>
      }
    </form>
  `,
})
export class EaFilterBar {
  readonly statuses = input<readonly StatusOption[]>([]);
  /** Libellé du champ de recherche ; null : pas de recherche. */
  readonly searchLabel = input<string | null>(null);
  readonly withPeriod = input(true);

  protected readonly periods = PERIODS;
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly query = toSignal(
    this.route.queryParamMap.pipe(
      map((p) => Object.fromEntries(p.keys.map((k) => [k, p.get(k) ?? undefined]))),
    ),
    { initialValue: {} as Record<string, string | undefined> },
  );

  /** Les filtres courants, lus dans l'URL. */
  readonly filters = computed<Filters>(() => filtersFromQuery(this.query(), new Date()));

  protected setPeriod(period: PeriodId): void {
    if (period === 'perso') {
      const f = this.filters();
      this.patch({ ...filtersToQuery({ ...f, period }), periode: 'perso' });
    } else {
      this.patch({ periode: period, du: null, au: null });
    }
  }

  protected setBound(key: 'du' | 'au', value: string): void {
    this.patch({ periode: 'perso', [key]: value || null });
  }

  /** Écrit dans l'URL (sans entrée d'historique), en gardant les autres paramètres (page, tri). */
  protected patch(params: Record<string, string | null>): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { ...params, page: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
