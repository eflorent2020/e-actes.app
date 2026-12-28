import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import type uPlot from 'uplot';

/** Une série temporelle : libellé et valeurs alignées sur `times`. */
export interface TimeSeries {
  label: string;
  values: readonly (number | null)[];
}

/** Les cumuls d'un empilement : la série i porte la somme des séries 0…i (fonction pure, testée). */
export function stackSeries(series: readonly TimeSeries[]): (number | null)[][] {
  const sums: (number | null)[][] = [];
  series.forEach((s, i) => {
    sums.push(s.values.map((v, j) => (v ?? 0) + (i > 0 ? (sums[i - 1][j] ?? 0) : 0)));
  });
  return sums;
}

/** Motifs de trait pour distinguer les séries comparées sans la couleur (SPEC-00-socle.md §5.1). */
const DASHES: number[][] = [[], [6, 4], [2, 3], [10, 3, 2, 3]];

/**
 * Séries temporelles denses de l'administration (`ea-chart-line`, `ea-chart-stack` avec `stacked`), sur
 * **uPlot**, chargé paresseusement à l'affichage (jamais dans le site public ni l'espace client). Axe des temps à
 * l'heure de Paris, unité dans le titre, légende cliquable (masquer une série), info-bulle au survol et au
 * clavier (flèches), couleurs lues dans les jetons CSS, tableau équivalent dépliable.
 */
@Component({
  selector: 'ea-time-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <figure class="chart">
      <figcaption class="chart__title">{{ title() }}</figcaption>
      <div
        #plot
        class="chart__plot chart__plot--uplot"
        tabindex="0"
        role="group"
        [attr.aria-label]="title() + ' : flèches gauche et droite pour parcourir les dates'"
        (keydown)="key($event)"
      >
        @if (!ready()) {
          <div class="skeleton"><span class="skeleton__line" style="height: 12rem"></span></div>
        }
      </div>
      <details class="chart__table">
        <summary>Voir les données en tableau</summary>
        <table>
          <thead>
            <tr>
              <th scope="col">Date</th>
              @for (s of series(); track s.label) {
                <th scope="col" class="end">{{ s.label }}</th>
              }
            </tr>
          </thead>
          <tbody>
            @for (t of times(); track $index; let i = $index) {
              <tr>
                <td>{{ day(t) }}</td>
                @for (s of series(); track s.label) {
                  <td class="end num">{{ s.values[i] === null ? '—' : format()(s.values[i]!) }}</td>
                }
              </tr>
            }
          </tbody>
        </table>
      </details>
    </figure>
  `,
})
export class EaTimeChart {
  /** Titre avec l'unité : « Tokens par jour (tokens) », « Latence p95 (ms) ». */
  readonly title = input.required<string>();
  /** Instants en secondes Unix (UTC). */
  readonly times = input.required<readonly number[]>();
  readonly series = input.required<readonly TimeSeries[]>();
  readonly stacked = input(false);
  readonly format = input<(v: number) => string>((v) => String(v));
  readonly height = input(240);

  protected readonly ready = signal(false);
  private readonly plot = viewChild.required<ElementRef<HTMLElement>>('plot');
  private chart: uPlot | null = null;
  private lib: typeof uPlot | null = null;
  private cursorIndex = -1;

  private readonly dayFormat = new Intl.DateTimeFormat('fr-FR', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    timeZone: 'Europe/Paris',
  });
  protected readonly day = (t: number) => this.dayFormat.format(new Date(t * 1000));
  private readonly tick = new Intl.DateTimeFormat('fr-FR', {
    day: 'numeric',
    month: 'short',
    timeZone: 'Europe/Paris',
  });

  private readonly drawn = computed(() =>
    this.stacked() ? stackSeries(this.series()) : this.series().map((s) => [...s.values]),
  );

  constructor() {
    afterNextRender(async () => {
      const [{ default: lib }] = await Promise.all([
        import('uplot'),
        import('uplot/dist/uPlot.min.css'),
      ]);
      this.lib = lib;
      this.ready.set(true);
      this.render();
    });
    effect(() => {
      this.drawn();
      this.times();
      if (this.lib) this.render();
    });
    const observer =
      typeof ResizeObserver !== 'undefined' ? new ResizeObserver(() => this.resize()) : null;
    afterNextRender(() => observer?.observe(this.plot().nativeElement));
    inject(DestroyRef).onDestroy(() => {
      observer?.disconnect();
      this.chart?.destroy();
    });
  }

  private palette(): string[] {
    const style = getComputedStyle(this.plot().nativeElement);
    return [1, 2, 3, 4, 5, 6].map(
      (i) => style.getPropertyValue(`--chart-${i}`).trim() || '#a882ff',
    );
  }

  private render(): void {
    const lib = this.lib!;
    const el = this.plot().nativeElement;
    this.chart?.destroy();
    const colors = this.palette();
    const ink = getComputedStyle(el).getPropertyValue('--ink-3').trim() || '#888';
    const grid = getComputedStyle(el).getPropertyValue('--line').trim() || 'rgba(255,255,255,.1)';
    const raw = this.series();
    const fmt = this.format();
    const stacked = this.stacked();
    // Empilé : les cumuls sont tracés du plus grand au plus petit pour que chaque aire reste visible.
    const order = stacked ? raw.map((_, i) => raw.length - 1 - i) : raw.map((_, i) => i);
    const drawn = this.drawn();
    const opts: uPlot.Options = {
      width: el.clientWidth || 600,
      height: this.height(),
      tzDate: (ts) => lib.tzDate(new Date(ts * 1000), 'Europe/Paris'),
      cursor: { drag: { x: false, y: false } },
      legend: { live: true },
      axes: [
        {
          stroke: ink,
          grid: { stroke: grid },
          ticks: { stroke: grid },
          // « 30 nov. » à l'heure de Paris (le format par défaut d'uPlot est américain).
          values: (_u, splits) => splits.map((t) => this.tick.format(new Date(t * 1000))),
        },
        {
          stroke: ink,
          grid: { stroke: grid },
          ticks: { stroke: grid },
          size: 76,
          values: (_u, vals) => vals.map((v) => fmt(v)),
        },
      ],
      series: [
        { label: 'Date', value: (_u, v) => (v == null ? '—' : this.day(v)) },
        ...order.map((i) => ({
          label: raw[i].label,
          stroke: colors[i % colors.length],
          width: 2,
          dash: DASHES[i % DASHES.length],
          fill: stacked ? colors[i % colors.length] + '55' : undefined,
          // L'info-bulle montre la valeur de la série, pas le cumul.
          value: (_u: uPlot, _v: number | null, _s: number, idx: number | null) =>
            idx == null || raw[i].values[idx] == null ? '—' : fmt(raw[i].values[idx]!),
        })),
      ],
    };
    const data = [[...this.times()], ...order.map((i) => drawn[i])] as uPlot.AlignedData;
    el.querySelector('.skeleton')?.remove();
    this.chart = new lib(opts, data, el);
  }

  private resize(): void {
    const el = this.plot().nativeElement;
    if (this.chart && el.clientWidth)
      this.chart.setSize({ width: el.clientWidth, height: this.height() });
  }

  /** Flèches : déplace le curseur (et donc l'info-bulle de la légende) d'une date à l'autre. */
  protected key(event: KeyboardEvent): void {
    const chart = this.chart;
    const n = this.times().length;
    if (!chart || !n || (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft')) return;
    event.preventDefault();
    this.cursorIndex = Math.min(
      n - 1,
      Math.max(0, this.cursorIndex + (event.key === 'ArrowRight' ? 1 : -1)),
    );
    const left = chart.valToPos(this.times()[this.cursorIndex], 'x');
    chart.setCursor({ left, top: chart.over.clientHeight / 2 });
  }
}
