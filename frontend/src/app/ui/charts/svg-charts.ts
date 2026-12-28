import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

import { barLayout, gaugeModel, niceMax, sparklinePath, stackedBars } from './geometry';

/** Une sparkline (`ea-sparkline`) : tendance seule, sans axe ; le texte équivalent dit le début et la fin. */
@Component({
  selector: 'ea-sparkline',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg
      class="sparkline"
      [attr.viewBox]="'0 0 ' + width() + ' ' + height()"
      [attr.width]="width()"
      [attr.height]="height()"
      role="img"
      [attr.aria-label]="label()"
    >
      <path [attr.d]="path()" fill="none" stroke="currentColor" stroke-width="1.5" />
    </svg>
  `,
})
export class EaSparkline {
  readonly values = input.required<readonly number[]>();
  readonly width = input(120);
  readonly height = input(28);
  /** Texte équivalent, ex. « Tokens sur 30 jours : de 1,2 M à 1,8 M ». */
  readonly label = input.required<string>();
  protected readonly path = computed(() =>
    sparklinePath(this.values(), this.width(), this.height()),
  );
}

/**
 * Jauge de budget (`ea-gauge`) : inclus de l'offre puis portefeuille, empilés ; repères à 80 % et 100 % de
 * l'inclus ; le texte (visible) dit la même chose que la barre, pour les lecteurs d'écran comme pour tous.
 */
@Component({
  selector: 'ea-gauge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="gauge" [class]="'gauge gauge--' + model().level">
      <div class="gauge__bar" aria-hidden="true">
        <span class="gauge__seg gauge__seg--included" [style.width.%]="model().includedPct"></span>
        <span class="gauge__seg gauge__seg--wallet" [style.width.%]="model().walletPct"></span>
        @if (included() > 0) {
          <span class="gauge__mark" [style.left.%]="mark(0.8)"></span>
          <span class="gauge__mark gauge__mark--full" [style.left.%]="mark(1)"></span>
        }
      </div>
      <p class="gauge__text">
        <strong class="num">{{ pct() }}</strong> {{ text() }}
      </p>
    </div>
  `,
})
export class EaGauge {
  readonly used = input.required<number>();
  readonly included = input.required<number>();
  readonly wallet = input(0);
  /** Phrase après le pourcentage : « de l’inclus du mois consommés ». */
  readonly text = input('de l’inclus consommés');
  protected readonly model = computed(() =>
    gaugeModel(this.used(), this.included(), this.wallet()),
  );
  protected readonly pct = computed(() => `${Math.round(this.model().usedPct)} %`);

  protected mark(ratio: number): number {
    return ((this.included() * ratio) / Math.max(this.included() + this.wallet(), 1)) * 100;
  }
}

/** Une barre d'un graphique en barres. */
export interface BarDatum {
  label: string;
  value: number;
}

/**
 * Graphique en barres (`ea-chart-bar`) : unité dans le titre, info-bulle au survol **et au clavier** (flèches
 * sur le graphique), tableau équivalent dépliable. `format` met la valeur en forme (montant, tokens…).
 */
@Component({
  selector: 'ea-chart-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <figure class="chart">
      <figcaption class="chart__title">{{ title() }}</figcaption>
      <div
        class="chart__plot"
        tabindex="0"
        role="group"
        [attr.aria-label]="title() + ' : flèches gauche et droite pour parcourir les valeurs'"
        (keydown)="key($event)"
        (mouseleave)="active.set(null)"
        (blur)="active.set(null)"
      >
        <svg
          [attr.viewBox]="'0 0 ' + w + ' ' + (h + 18)"
          preserveAspectRatio="none"
          aria-hidden="true"
        >
          <line class="chart__axis" x1="0" [attr.y1]="h" [attr.x2]="w" [attr.y2]="h" />
          @for (b of bars(); track $index) {
            <rect
              class="chart__bar"
              [class.is-active]="active() === $index"
              [attr.x]="b.x"
              [attr.y]="b.y"
              [attr.width]="b.w"
              [attr.height]="b.h"
              (mouseenter)="active.set($index)"
            />
          }
        </svg>
        <div class="chart__labels" aria-hidden="true">
          @for (d of data(); track $index) {
            <span>{{ d.label }}</span>
          }
        </div>
        @if (active() !== null) {
          <p class="chart__tip" role="status">
            {{ data()[active()!].label }} : <strong>{{ format()(data()[active()!].value) }}</strong>
          </p>
        }
      </div>
      <details class="chart__table">
        <summary>Voir les données en tableau</summary>
        <table>
          <thead>
            <tr>
              <th scope="col">{{ categoryLabel() }}</th>
              <th scope="col" class="end">{{ valueLabel() }}</th>
            </tr>
          </thead>
          <tbody>
            @for (d of data(); track $index) {
              <tr>
                <td>{{ d.label }}</td>
                <td class="end num">{{ format()(d.value) }}</td>
              </tr>
            }
          </tbody>
        </table>
      </details>
    </figure>
  `,
})
export class EaChartBar {
  /** Titre avec l'unité : « Chiffre d’affaires par mois (€ HT) ». */
  readonly title = input.required<string>();
  readonly data = input.required<readonly BarDatum[]>();
  readonly format = input<(v: number) => string>((v) => String(v));
  readonly categoryLabel = input('Période');
  readonly valueLabel = input('Valeur');

  protected readonly w = 600;
  protected readonly h = 180;
  protected readonly active = signal<number | null>(null);
  protected readonly bars = computed(() => {
    const values = this.data().map((d) => d.value);
    return barLayout(values, this.w, this.h, niceMax(Math.max(0, ...values)));
  });

  protected key(event: KeyboardEvent): void {
    const n = this.data().length;
    if (!n || (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft')) return;
    event.preventDefault();
    const current = this.active() ?? (event.key === 'ArrowRight' ? -1 : n);
    this.active.set((current + (event.key === 'ArrowRight' ? 1 : -1) + n) % n);
  }
}

/**
 * Barres empilées (`ea-chart-stack` en SVG, pour l'espace client : dépense par jour et par modèle) : couleurs et
 * motifs par série, légende, info-bulle au survol et au clavier (total du jour et détail), tableau équivalent.
 */
@Component({
  selector: 'ea-chart-stack-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <figure class="chart">
      <figcaption class="chart__title">{{ title() }}</figcaption>
      <ul class="chart__legend" role="list">
        @for (s of series(); track s; let k = $index) {
          <li><span class="chart__swatch" [attr.data-series]="k % 6"></span>{{ s }}</li>
        }
      </ul>
      <div
        class="chart__plot"
        tabindex="0"
        role="group"
        [attr.aria-label]="title() + ' : flèches gauche et droite pour parcourir les jours'"
        (keydown)="key($event)"
        (mouseleave)="active.set(null)"
        (blur)="active.set(null)"
      >
        <svg [attr.viewBox]="'0 0 ' + w + ' ' + h" preserveAspectRatio="none" aria-hidden="true">
          <line class="chart__axis" x1="0" [attr.y1]="h" [attr.x2]="w" [attr.y2]="h" />
          @for (r of rects(); track $index) {
            <rect
              class="chart__seg"
              [attr.data-series]="r.s % 6"
              [class.is-active]="active() === r.i"
              [attr.x]="r.x"
              [attr.y]="r.y"
              [attr.width]="r.w"
              [attr.height]="r.h"
              (mouseenter)="active.set(r.i)"
            />
          }
        </svg>
        <div class="chart__labels" aria-hidden="true">
          @for (l of labels(); track $index; let i = $index) {
            <span>{{ i % labelStep() === 0 ? l : '' }}</span>
          }
        </div>
        @if (active() !== null) {
          <p class="chart__tip" role="status">{{ tip() }}</p>
        }
      </div>
      <details class="chart__table">
        <summary>Voir les données en tableau</summary>
        <table>
          <thead>
            <tr>
              <th scope="col">{{ categoryLabel() }}</th>
              @for (s of series(); track s) {
                <th scope="col" class="end">{{ s }}</th>
              }
            </tr>
          </thead>
          <tbody>
            @for (l of labels(); track $index; let i = $index) {
              <tr>
                <td>{{ l }}</td>
                @for (row of values(); track $index) {
                  <td class="end num">{{ format()(row[i] ?? 0) }}</td>
                }
              </tr>
            }
          </tbody>
        </table>
      </details>
    </figure>
  `,
})
export class EaChartStackBar {
  readonly title = input.required<string>();
  /** Libellés des colonnes (jours…). */
  readonly labels = input.required<readonly string[]>();
  /** Noms des séries (modèles…). */
  readonly series = input.required<readonly string[]>();
  /** values[s][i]. */
  readonly values = input.required<readonly (readonly number[])[]>();
  readonly format = input<(v: number) => string>((v) => String(v));
  readonly categoryLabel = input('Jour');

  protected readonly w = 600;
  protected readonly h = 180;
  protected readonly active = signal<number | null>(null);
  protected readonly rects = computed(() => stackedBars(this.values(), this.w, this.h));
  /** Une étiquette sur deux, quatre… quand les colonnes sont nombreuses. */
  protected readonly labelStep = computed(() => Math.max(1, Math.ceil(this.labels().length / 10)));
  protected readonly tip = computed(() => {
    const i = this.active();
    if (i === null) return '';
    const parts = this.series()
      .map((s, k) => ({ s, v: this.values()[k]?.[i] ?? 0 }))
      .filter((p) => p.v > 0)
      .map((p) => `${p.s} ${this.format()(p.v)}`);
    const total = this.values().reduce((sum, row) => sum + (row[i] ?? 0), 0);
    return `${this.labels()[i]} : ${this.format()(total)}${parts.length ? ' — ' + parts.join(', ') : ''}`;
  });

  protected key(event: KeyboardEvent): void {
    const n = this.labels().length;
    if (!n || (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft')) return;
    event.preventDefault();
    const current = this.active() ?? (event.key === 'ArrowRight' ? -1 : n);
    this.active.set((current + (event.key === 'ArrowRight' ? 1 : -1) + n) % n);
  }
}
