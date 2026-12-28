import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';

import { LlmApi, usageCsvUrl } from '../../../api/llm.api';
import type { LlmRequestLine } from '../../../api/types';
import { authErrorMessage } from '../../../auth/auth-errors';
import { AccountSummary } from '../../../state/account-summary';
import { creditsSentence } from '../../../state/account-summary.logic';
import { EaChartBar, EaChartStackBar, EaGauge } from '../../../ui/charts/svg-charts';
import { EaCellDef, EaDataTable, type Column } from '../../../ui/data/data-table';
import { EaDate, EaMoney } from '../../../ui/data/display';
import { dateShort, integer, moneyMicros, tokens } from '../../../ui/data/format';
import { EaIcon } from '../../../ui/icon';
import { EaEmpty, EaError, EaSkeleton } from '../../../ui/states';
import { appendRequests, dailySeries, nextBefore, periodText, tokensText } from './assistant.logic';

const PAGE = 50;

/**
 * Consommation de l'assistant IA (SPEC-10-espace-client.md §4.2) : jauge et phrase de synthèse, dépense par jour et
 * par modèle, par clé, historique des 12 périodes, export CSV, journal des requêtes (métadonnées seulement).
 */
@Component({
  selector: 'ea-ai-consumption',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EaGauge,
    EaChartBar,
    EaChartStackBar,
    EaDataTable,
    EaCellDef,
    EaDate,
    EaMoney,
    EaIcon,
    EaSkeleton,
    EaError,
    EaEmpty,
  ],
  template: `
    @if (summary.usage().failed) {
      <ea-error message="La consommation n’a pas pu être chargée." (retry)="summary.reload()" />
    } @else if (!summary.usage().value) {
      <ea-skeleton [lines]="4" label="Chargement de la consommation…" />
    } @else {
      <div class="stat">
        <p class="stat__label">Période {{ period() }}</p>
        <ea-gauge
          [used]="spent()"
          [included]="allowance()"
          [wallet]="summary.credits().walletLeft"
        />
        <p class="stat__line">{{ sentence() }}</p>
        @if (thresholds().length) {
          <p class="stat__line">Alertes à {{ thresholds().join(' %, ') }} % de l’inclus.</p>
        }
      </div>

      @if (series().days.length) {
        <ea-chart-stack-bar
          title="Dépense par jour et par modèle (€ HT)"
          [labels]="dayLabels()"
          [series]="series().models"
          [values]="series().values"
          [format]="money"
        />
      } @else {
        <ea-empty title="Aucune requête sur cette période" icon="spark">
          <p>La dépense par jour apparaîtra ici dès la première question à l’assistant.</p>
        </ea-empty>
      }

      @if (byKey().length) {
        <h3 class="section-title">Par clé</h3>
        <ea-data-table
          caption="Dépense par clé"
          [columns]="keyColumns"
          [rows]="byKey()"
          [localSort]="true"
        >
          <ng-template eaCell="spent" let-row
            ><ea-money [value]="row.spent_micro_eur" unit="micros"
          /></ng-template>
        </ea-data-table>
      }

      @if (history().length > 1) {
        <ea-chart-bar
          title="Dépense des 12 dernières périodes (€ HT)"
          [data]="history()"
          [format]="money"
          categoryLabel="Période"
          valueLabel="€ HT"
        />
      }

      <p class="secret-once__actions">
        <a class="btn btn--secondary btn--sm" [href]="csv()" download>
          <ea-icon name="download" [size]="14" /> Exporter les requêtes (CSV)
        </a>
      </p>

      <h3 class="section-title">Journal des requêtes</h3>
      <p class="field__hint">
        Aucun contenu de vos échanges n’est conservé : seules ces métadonnées le sont, 3 mois.
      </p>
      @if (requestsError(); as message) {
        <ea-error [message]="message" (retry)="loadRequests(true)" />
      } @else if (requests() === null) {
        <ea-skeleton [lines]="3" />
      } @else {
        <ea-data-table
          caption="Journal des requêtes"
          [columns]="requestColumns"
          [rows]="requests()!"
          emptyText="Aucune requête pour l’instant."
        >
          <ng-template eaCell="at" let-row
            ><ea-date [value]="row.created_at" mode="detail"
          /></ng-template>
          <ng-template eaCell="billed" let-row>
            <ea-money [value]="row.billed_micro_eur" unit="micros" [detail]="true" />
          </ng-template>
        </ea-data-table>
        @if (before()) {
          <p>
            <button
              type="button"
              class="btn btn--secondary btn--sm"
              [disabled]="loadingMore()"
              (click)="loadRequests(false)"
            >
              Charger plus
            </button>
          </p>
        }
      }
    }
  `,
})
export class EaAiConsumption implements OnInit {
  protected readonly summary = inject(AccountSummary);
  private readonly llm = inject(LlmApi);

  protected readonly requests = signal<LlmRequestLine[] | null>(null);
  protected readonly requestsError = signal<string | null>(null);
  protected readonly before = signal<string | null>(null);
  protected readonly loadingMore = signal(false);
  protected readonly money = (micros: number) => moneyMicros(micros);

  private readonly usage = computed(() => this.summary.usage().value);
  protected readonly period = computed(() => periodText(this.usage()));
  protected readonly allowance = computed(
    () => this.usage()?.periods?.[0]?.allowance_micro_eur ?? 0,
  );
  protected readonly spent = computed(() => this.usage()?.periods?.[0]?.spent_micro_eur ?? 0);
  protected readonly sentence = computed(() => creditsSentence(this.summary.credits()));
  protected readonly thresholds = computed(() => this.usage()?.alert_thresholds ?? []);
  protected readonly series = computed(() => dailySeries(this.usage()?.by_day));
  protected readonly dayLabels = computed(() =>
    this.series().days.map((d) => dateShort(`${d}T12:00:00Z`).replace(/ \d{4}$/, '')),
  );
  protected readonly byKey = computed(() => this.usage()?.by_key ?? []);
  protected readonly history = computed(() =>
    [...(this.usage()?.periods ?? [])].reverse().map((p) => ({
      label: dateShort(p.period_start ?? '').replace(/^\d+ /, ''),
      value: p.spent_micro_eur ?? 0,
    })),
  );
  protected readonly csv = computed(() =>
    usageCsvUrl(this.usage()?.periods?.[0]?.period_start ?? undefined),
  );

  protected readonly keyColumns: Column<
    NonNullable<ReturnType<EaAiConsumption['byKey']>>[number]
  >[] = [
    { key: 'name', label: 'Clé', value: (r) => `${r.name} (${r.prefix}…)`, sortable: true },
    {
      key: 'kind',
      label: 'Type',
      value: (r) => (r.kind === 'DEVICE' ? 'appareil' : 'personnelle'),
    },
    {
      key: 'requests',
      label: 'Requêtes',
      value: (r) => r.requests ?? 0,
      align: 'end',
      sortable: true,
    },
    {
      key: 'spent',
      label: 'Dépense',
      value: (r) => r.spent_micro_eur ?? 0,
      align: 'end',
      sortable: true,
    },
  ];

  protected readonly requestColumns: Column<LlmRequestLine>[] = [
    { key: 'at', label: 'Date', value: (r) => r.created_at },
    { key: 'model', label: 'Modèle', value: (r) => r.model ?? null },
    { key: 'region', label: 'Zone', value: (r) => r.region ?? null, optional: true },
    {
      key: 'stream',
      label: 'Flux',
      value: (r) => (r.stream ? 'oui' : 'non'),
      optional: true,
      hidden: true,
    },
    {
      key: 'status',
      label: 'Statut',
      value: (r) => (r.status === 'DONE' ? 'terminée' : (r.status ?? '').toLowerCase()),
    },
    {
      key: 'tokens',
      label: 'Tokens (entrée → sortie)',
      value: (r) => tokensText(r, tokens),
      optional: true,
    },
    { key: 'billed', label: 'Montant', value: (r) => r.billed_micro_eur ?? 0, align: 'end' },
    {
      key: 'duration',
      label: 'Durée',
      value: (r) =>
        r.duration_ms == null ? null : `${integer(Math.round(r.duration_ms / 100) / 10)} s`,
      align: 'end',
      optional: true,
      hidden: true,
    },
  ];

  ngOnInit(): void {
    this.loadRequests(true);
  }

  protected loadRequests(reset: boolean): void {
    this.requestsError.set(null);
    this.loadingMore.set(!reset);
    this.llm.requests(reset ? undefined : (this.before() ?? undefined), PAGE).subscribe({
      next: (page) => {
        this.loadingMore.set(false);
        this.requests.set(reset ? page : appendRequests(this.requests() ?? [], page));
        this.before.set(nextBefore(page, PAGE));
      },
      error: (err) => {
        this.loadingMore.set(false);
        this.requestsError.set(authErrorMessage(err));
      },
    });
  }
}
