import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import { EaCellDef, EaDataTable, type Column } from '../../ui/data/data-table';
import {
  EaCopyField,
  EaDate,
  EaMoney,
  EaStat,
  EaStatusBadge,
  EaTimeline,
} from '../../ui/data/display';
import { EaFilterBar, type StatusOption } from '../../ui/data/filter-bar';
import { tokens } from '../../ui/data/format';
import { EaNotice } from '../../ui/states';
import { EaChartBar, EaGauge, EaSparkline } from '../../ui/charts/svg-charts';
import { EaTimeChart, type TimeSeries } from '../../ui/charts/time-chart';
import { integer, moneyCents } from '../../ui/data/format';

export const routeMeta: RouteMeta = {
  title: 'Composants · Administration · alex-app.fr',
};

interface DemoOrder {
  id: string;
  client: string;
  status: string;
  amountCents: number;
  tokens: number;
  at: string;
}

const DEMO: DemoOrder[] = Array.from({ length: 47 }, (_, i) => ({
  id: `CMD-${String(1000 + i)}`,
  client: ['Cabinet Martin', 'Étude Durand', 'SCP Bernard', 'Cabinet Petit', 'AARPI Leroy'][i % 5],
  status: ['PAID', 'PENDING_PAYMENT', 'FAILED', 'REFUNDED', 'PARTIALLY_REFUNDED'][i % 5],
  amountCents: 4900 + ((i * 1733) % 20000),
  tokens: (i * 98_765) % 2_500_000,
  at: new Date(Date.UTC(2026, 11, 28 - (i % 20), 9 + (i % 8), 15)).toISOString(),
}));

/**
 * Banc d'essai des composants de données (IMPLEMENTATION-socle.md, phase 6) : réservé aux admins, non listé dans
 * le menu, **données fictives**. Sert à la revue visuelle (clair / sombre, mobile) avant les écrans F2 à F7.
 */
@Component({
  selector: 'ea-admin-composants',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EaDataTable,
    EaCellDef,
    EaFilterBar,
    EaStat,
    EaMoney,
    EaDate,
    EaStatusBadge,
    EaCopyField,
    EaTimeline,
    EaNotice,
    EaSparkline,
    EaGauge,
    EaChartBar,
    EaTimeChart,
  ],
  template: `
    <h1 class="admin__title">Composants</h1>
    <ea-notice>Banc d’essai : toutes les données de cette page sont fictives.</ea-notice>

    <h2>Indicateurs</h2>
    <div class="stats">
      <ea-stat
        label="Chiffre d’affaires du mois"
        value="12 480,00 €"
        unit="HT"
        [delta]="8.4"
        deltaLabel="vs mois précédent"
      />
      <ea-stat
        label="Coût fournisseurs IA"
        value="1 932,10 €"
        unit="HT"
        [delta]="12"
        [goodWhenUp]="false"
      />
      <ea-stat label="Tokens consommés" [value]="tok(48_200_000)" unit="tokens" [delta]="-3.5">
        <ea-sparkline [values]="trend" label="Tokens sur 14 jours : en baisse de 3,5 %" />
      </ea-stat>
      <ea-stat label="Taux d’erreur" value="0,4" unit="%" [delta]="0" [goodWhenUp]="false" />
    </div>

    <h2>Jauges</h2>
    <div class="stats">
      <ea-gauge [used]="62" [included]="100" text="de l’inclus du mois consommés" />
      <ea-gauge [used]="86" [included]="100" text="de l’inclus du mois consommés" />
      <ea-gauge
        [used]="135"
        [included]="100"
        [wallet]="100"
        text="de l’inclus consommés, crédits entamés"
      />
    </div>

    <h2>Graphiques</h2>
    <div class="form">
      <ea-chart-bar
        title="Chiffre d’affaires par mois (€ HT)"
        [data]="revenue"
        [format]="money"
        valueLabel="€ HT"
        categoryLabel="Mois"
      />
      <ea-time-chart
        title="Latence p95 par route (ms)"
        [times]="times"
        [series]="latency"
        [format]="ms"
      />
      <ea-time-chart
        title="Tokens par jour, par client (tokens)"
        [times]="times"
        [series]="usage"
        [stacked]="true"
        [format]="tok"
      />
    </div>

    <h2>Filtres et tableau</h2>
    <ea-filter-bar [statuses]="statuses" searchLabel="Client ou commande" />
    <ea-data-table
      caption="Commandes (fictives)"
      [columns]="columns"
      [rows]="pageRows()"
      [localSort]="true"
      [page]="page()"
      [pageSize]="10"
      [total]="rows.length"
      [clickable]="true"
      (pageChange)="page.set($event)"
      (rowOpen)="opened.set($event.id)"
    >
      <ng-template eaCell="status" let-row><ea-status-badge [status]="row.status" /></ng-template>
      <ng-template eaCell="amount" let-row
        ><ea-money [value]="row.amountCents" tax="HT"
      /></ng-template>
      <ng-template eaCell="at" let-row><ea-date [value]="row.at" /></ng-template>
    </ea-data-table>
    @if (opened(); as id) {
      <p class="field__hint" aria-live="polite">Ligne ouverte : {{ id }}</p>
    }

    <h2>Statuts</h2>
    <p class="secret-once__actions">
      @for (s of allStatuses; track s) {
        <ea-status-badge [status]="s" />
      }
    </p>

    <h2>Valeurs copiables</h2>
    <div class="form">
      <ea-copy-field label="URL de base" value="https://api.alex-app.fr/llm/v1" />
      <ea-copy-field label="Clé (exemple)" value="alx_exemple_0000000000000000" [masked]="true" />
    </div>

    <h2>Historique</h2>
    <ea-timeline [events]="events" />
  `,
})
export default class AdminComposantsPage {
  protected readonly rows = DEMO;
  protected readonly page = signal(0);
  protected readonly opened = signal<string | null>(null);
  protected readonly pageRows = computed(() =>
    this.rows.slice(this.page() * 10, this.page() * 10 + 10),
  );
  protected readonly tok = tokens;
  protected readonly money = (cents: number) => moneyCents(cents);
  protected readonly ms = (v: number) => `${integer(v)} ms`;
  protected readonly trend = [52, 50, 51, 49, 53, 48, 47, 49, 46, 47, 45, 46, 44, 45];
  protected readonly revenue = ['juil.', 'août', 'sept.', 'oct.', 'nov.', 'déc.'].map(
    (label, i) => ({
      label,
      value: [610000, 540000, 820000, 905000, 1102000, 1248000][i],
    }),
  );
  protected readonly times = Array.from(
    { length: 30 },
    (_, i) => Date.UTC(2026, 10, 29 + i) / 1000,
  );
  protected readonly latency: TimeSeries[] = ['claude-sonnet', 'mistral-large', 'gpt-4.1'].map(
    (label, k) => ({
      label,
      values: this.times.map((_, i) => 800 + k * 350 + Math.round(200 * Math.sin(i / 3 + k))),
    }),
  );
  protected readonly usage: TimeSeries[] = ['Cabinet Martin', 'Étude Durand', 'SCP Bernard'].map(
    (label, k) => ({
      label,
      values: this.times.map((_, i) => 200_000 * (3 - k) + ((i * 37_000 * (k + 1)) % 300_000)),
    }),
  );

  protected readonly statuses: StatusOption[] = [
    { value: 'PAID', label: 'Payée' },
    { value: 'PENDING_PAYMENT', label: 'Paiement en attente' },
    { value: 'FAILED', label: 'Échec' },
  ];
  protected readonly allStatuses = [
    'TRIALING',
    'ACTIVE',
    'PAST_DUE',
    'CANCELED',
    'PAID',
    'FAILED',
    'DISPUTED',
    'QUARANTINE',
  ];

  protected readonly columns: Column<DemoOrder>[] = [
    { key: 'id', label: 'Commande', value: (r) => r.id, sortable: true },
    { key: 'client', label: 'Client', value: (r) => r.client, sortable: true },
    { key: 'status', label: 'Statut', value: (r) => r.status, sortable: true },
    { key: 'amount', label: 'Montant', value: (r) => r.amountCents, sortable: true, align: 'end' },
    {
      key: 'tokens',
      label: 'Tokens',
      value: (r) => tokens(r.tokens),
      align: 'end',
      optional: true,
    },
    { key: 'at', label: 'Date', value: (r) => r.at, sortable: true, optional: true },
  ];

  protected readonly events = [
    {
      at: '2026-12-28T14:04:00Z',
      title: 'Remboursement partiel de 20,00 €',
      actor: 'admin@exemple.fr',
      detail: 'Geste commercial',
    },
    { at: '2026-12-20T09:30:00Z', title: 'Paiement reçu', actor: 'Prestataire de paiement' },
    { at: '2026-12-20T09:29:00Z', title: 'Commande créée', actor: 'Cabinet Martin' },
  ];
}
