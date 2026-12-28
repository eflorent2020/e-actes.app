import {
  ChangeDetectionStrategy,
  Component,
  Directive,
  TemplateRef,
  computed,
  contentChildren,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import { EaIcon } from '../icon';
import { type CellValue, type Sort, nextSort, pageCount, rangeText, sortRows } from './table';

/** Une colonne : clé, en-tête, valeur (tri, texte par défaut), alignement ; `optional` : masquable. */
export interface Column<T> {
  key: string;
  label: string;
  value: (row: T) => CellValue;
  sortable?: boolean;
  align?: 'start' | 'end';
  optional?: boolean;
  /** Masquée au départ (colonne `optional` que l'utilisateur peut réafficher). */
  hidden?: boolean;
}

/** Le rendu d'une cellule, quand le texte ne suffit pas : `<ng-template eaCell="statut" let-row>…`. */
@Directive({ selector: 'ng-template[eaCell]' })
export class EaCellDef {
  readonly eaCell = input.required<string>();
  readonly template = inject<TemplateRef<{ $implicit: unknown }>>(TemplateRef);
}

/**
 * Le tableau de données de l'administration (SPEC-00-socle.md §5, `ea-data-table`) : tri par en-tête (local, ou
 * signalé au parent pour un tri serveur), pagination par page ou par curseur, colonnes masquables, lignes
 * ouvrables au clic et au clavier, lien d'export quand l'API en fournit un ; en cartes sous 768 px.
 */
@Component({
  selector: 'ea-data-table',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, EaIcon],
  template: `
    <div class="data-table">
      <div class="data-table__tools">
        @if (optionalColumns().length) {
          <details class="data-table__columns">
            <summary class="btn btn--ghost btn--sm">
              <ea-icon name="sliders" [size]="14" /> Colonnes
            </summary>
            <div class="data-table__menu">
              @for (c of optionalColumns(); track c.key) {
                <label>
                  <input
                    type="checkbox"
                    [checked]="!hidden().has(c.key)"
                    (change)="toggle(c.key)"
                  />
                  {{ c.label }}
                </label>
              }
            </div>
          </details>
        }
        @if (exportHref(); as href) {
          <a class="btn btn--ghost btn--sm" [href]="href" download>
            <ea-icon name="download" [size]="14" /> Exporter (CSV)
          </a>
        }
      </div>
      <table>
        <caption class="visually-hidden">
          {{
            caption()
          }}
        </caption>
        <thead>
          <tr>
            @for (c of visibleColumns(); track c.key) {
              <th scope="col" [class.end]="c.align === 'end'" [attr.aria-sort]="ariaSort(c.key)">
                @if (c.sortable) {
                  <button type="button" class="data-table__sort" (click)="sortBy(c.key)">
                    {{ c.label }}
                    @if (sortIcon(c.key); as icon) {
                      <ea-icon [name]="icon" [size]="12" />
                    }
                  </button>
                } @else {
                  {{ c.label }}
                }
              </th>
            }
          </tr>
        </thead>
        <tbody>
          @for (row of shownRows(); track $index) {
            <tr
              [class.is-clickable]="clickable()"
              [attr.tabindex]="clickable() ? 0 : null"
              (click)="open(row)"
              (keydown.enter)="open(row)"
            >
              @for (c of visibleColumns(); track c.key) {
                <td [class.end]="c.align === 'end'" [attr.data-label]="c.label">
                  @if (cellTemplate(c.key); as tpl) {
                    <ng-container *ngTemplateOutlet="tpl; context: { $implicit: row }" />
                  } @else {
                    {{ c.value(row) ?? '—' }}
                  }
                </td>
              }
            </tr>
          } @empty {
            <tr>
              <td class="data-table__empty" [attr.colspan]="visibleColumns().length">
                {{ emptyText() }}
              </td>
            </tr>
          }
        </tbody>
      </table>
      @if (total() !== null || hasNext() || page() > 0) {
        <nav class="data-table__pager" aria-label="Pagination">
          @if (total() !== null) {
            <span class="num">{{ range() }}</span>
          }
          <button
            type="button"
            class="btn btn--secondary btn--sm"
            [disabled]="page() === 0"
            (click)="pageChange.emit(page() - 1)"
          >
            <ea-icon name="arrow-left" [size]="14" /> Précédent
          </button>
          <button
            type="button"
            class="btn btn--secondary btn--sm"
            [disabled]="!canNext()"
            (click)="pageChange.emit(page() + 1)"
          >
            Suivant <ea-icon name="arrow-right" [size]="14" />
          </button>
        </nav>
      }
    </div>
  `,
})
export class EaDataTable<T> {
  readonly columns = input.required<readonly Column<T>[]>();
  readonly rows = input.required<readonly T[]>();
  readonly caption = input.required<string>();
  /** Tri courant ; `localSort` : le tableau trie lui-même, sinon le parent recharge (sortChange). */
  readonly sort = input<Sort | null>(null);
  readonly localSort = input(false);
  /** Pagination serveur : page (0…), taille, total connu ; ou curseur : `hasNext`. */
  readonly page = input(0);
  readonly pageSize = input(20);
  readonly total = input<number | null>(null);
  readonly hasNext = input(false);
  readonly clickable = input(false);
  readonly exportHref = input<string | null>(null);
  readonly emptyText = input('Aucun résultat pour ces filtres.');

  readonly sortChange = output<Sort>();
  readonly pageChange = output<number>();
  readonly rowOpen = output<T>();

  private readonly cells = contentChildren(EaCellDef);
  private readonly localSortState = signal<Sort | null>(null);
  /** null tant que l'utilisateur n'a rien changé : les colonnes `hidden` sont alors masquées. */
  private readonly hiddenChoice = signal<Set<string> | null>(null);
  protected readonly hidden = computed(
    () =>
      this.hiddenChoice() ??
      new Set(
        this.columns()
          .filter((c) => c.hidden)
          .map((c) => c.key),
      ),
  );

  protected readonly currentSort = computed(() =>
    this.localSort() ? (this.localSortState() ?? this.sort()) : this.sort(),
  );
  protected readonly visibleColumns = computed(() =>
    this.columns().filter((c) => !this.hidden().has(c.key)),
  );
  protected readonly optionalColumns = computed(() => this.columns().filter((c) => c.optional));
  protected readonly shownRows = computed(() => {
    if (!this.localSort()) return this.rows();
    const byKey = new Map(this.columns().map((c) => [c.key, c]));
    return sortRows(this.rows(), this.currentSort(), (row, key) => byKey.get(key)?.value(row));
  });
  protected readonly range = computed(() =>
    rangeText(this.page(), this.pageSize(), this.total() ?? 0),
  );
  protected readonly canNext = computed(() => {
    const total = this.total();
    return total === null ? this.hasNext() : this.page() + 1 < pageCount(total, this.pageSize());
  });

  protected cellTemplate(key: string): TemplateRef<{ $implicit: unknown }> | null {
    return this.cells().find((c) => c.eaCell() === key)?.template ?? null;
  }

  protected sortBy(key: string): void {
    const next = nextSort(this.currentSort(), key);
    if (this.localSort()) this.localSortState.set(next);
    this.sortChange.emit(next);
  }

  protected ariaSort(key: string): 'ascending' | 'descending' | null {
    const s = this.currentSort();
    return s?.key === key ? (s.dir === 'asc' ? 'ascending' : 'descending') : null;
  }

  /** Une flèche sur la colonne triée seulement (le sens est aussi dit par aria-sort). */
  protected sortIcon(key: string): string | null {
    const s = this.currentSort();
    return s?.key !== key ? null : s.dir === 'asc' ? 'arrow-up' : 'arrow-down';
  }

  protected toggle(key: string): void {
    const next = new Set(this.hidden());
    if (next.has(key)) next.delete(key);
    else next.add(key);
    this.hiddenChoice.set(next);
  }

  protected open(row: T): void {
    if (this.clickable()) this.rowOpen.emit(row);
  }
}
