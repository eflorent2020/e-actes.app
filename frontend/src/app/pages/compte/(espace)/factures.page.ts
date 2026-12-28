import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';
import { map } from 'rxjs';

import { BillingApi, invoicePdfUrl } from '../../../api/billing.api';
import type { BillingInvoice } from '../../../api/types';
import { authErrorMessage } from '../../../auth/auth-errors';
import { ROUTES } from '../../../routes';
import { AccountSummary } from '../../../state/account-summary';
import { EaCellDef, EaDataTable, type Column } from '../../../ui/data/data-table';
import { EaDate, EaMoney, EaStat } from '../../../ui/data/display';
import { dateShort, moneyCents } from '../../../ui/data/format';
import { EaIcon } from '../../../ui/icon';
import { EaEmpty, EaError, EaSkeleton } from '../../../ui/states';
import { filterInvoices, filtersFromQuery, invoiceYears, totals } from '../billing/invoices.logic';

export const routeMeta: RouteMeta = {
  title: 'Factures · Mon compte · alex-app.fr',
  meta: [
    { name: 'description', content: 'Vos factures et avoirs alex-app.fr, au format Factur-X.' },
  ],
};

/**
 * Factures et avoirs (SPEC-10-espace-client.md §5.1) : la raison n° 1 de venir sur le compte (le comptable). Totaux
 * de l'année en tête, filtres dans l'adresse, PDF Factur-X en lien direct.
 */
@Component({
  selector: 'ea-compte-factures',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    EaDataTable,
    EaCellDef,
    EaDate,
    EaMoney,
    EaStat,
    EaIcon,
    EaSkeleton,
    EaError,
    EaEmpty,
  ],
  template: `
    @if (all() === null) {
      <ea-skeleton [lines]="6" label="Chargement des factures…" />
    } @else if (error(); as message) {
      <ea-error [message]="message" (retry)="load()" />
    } @else if (!all()!.length) {
      <ea-empty title="Aucune facture pour l’instant" icon="file">
        <p>La première arrive à la fin de votre essai, ou dès votre premier achat.</p>
      </ea-empty>
    } @else {
      <form class="filter-bar" role="search" (submit)="$event.preventDefault()">
        <label class="filter-bar__field">
          <span>Année</span>
          <select class="input" (change)="patch({ annee: $any($event.target).value })">
            @for (y of years(); track y) {
              <option [value]="y" [selected]="filters().year === y">{{ y }}</option>
            }
            <option value="toutes" [selected]="filters().year === null">Toutes</option>
          </select>
        </label>
        <label class="filter-bar__field">
          <span>Type</span>
          <select class="input" (change)="patch({ type: $any($event.target).value || null })">
            <option value="" [selected]="!filters().kind">Factures et avoirs</option>
            <option value="facture" [selected]="filters().kind === 'INVOICE'">Factures</option>
            <option value="avoir" [selected]="filters().kind === 'CREDIT_NOTE'">Avoirs</option>
          </select>
        </label>
        <label class="filter-bar__field filter-bar__field--grow">
          <span>Numéro</span>
          <input
            class="input"
            type="search"
            [value]="filters().q"
            (change)="patch({ q: $any($event.target).value.trim() || null })"
          />
        </label>
      </form>

      <div class="stats">
        <ea-stat [label]="'Total HT ' + periodLabel()" [value]="money(sum().ht)" />
        <ea-stat [label]="'TVA ' + periodLabel()" [value]="money(sum().vat)" />
        <ea-stat [label]="'Total TTC ' + periodLabel()" [value]="money(sum().ttc)" />
      </div>

      <p class="secret-once__actions">
        <button
          type="button"
          class="btn btn--secondary btn--sm"
          [disabled]="downloading()"
          (click)="downloadAll()"
        >
          <ea-icon name="download" [size]="14" />
          {{ downloading() ? 'Téléchargement…' : 'Télécharger les ' + shown().length + ' PDF' }}
        </button>
      </p>

      <ea-data-table
        caption="Factures et avoirs"
        [columns]="columns"
        [rows]="shown()"
        [localSort]="true"
        [sort]="{ key: 'date', dir: 'desc' }"
        emptyText="Aucun document pour ces filtres."
      >
        <ng-template eaCell="number" let-row>
          <span class="docs__name">{{ row.number }}</span>
          @if (row.kind === 'CREDIT_NOTE') {
            <span class="badge badge--info">Avoir</span>
            @if (row.correctsNumber) {
              <span class="stat__line">corrige {{ row.correctsNumber }}</span>
            }
          }
        </ng-template>
        <ng-template eaCell="date" let-row
          ><ea-date [value]="row.issuedAt" mode="short"
        /></ng-template>
        <ng-template eaCell="ht" let-row><ea-money [value]="row.totalHtCents" /></ng-template>
        <ng-template eaCell="vat" let-row><ea-money [value]="row.totalVatCents" /></ng-template>
        <ng-template eaCell="ttc" let-row><ea-money [value]="row.totalTtcCents" /></ng-template>
        <ng-template eaCell="pdf" let-row>
          <a class="btn btn--ghost btn--sm" [href]="pdf(row.id)" download>
            <ea-icon name="download" [size]="14" /> PDF
          </a>
        </ng-template>
      </ea-data-table>

      <p class="field__hint">
        Factures électroniques au format Factur-X (PDF/A-3 avec données structurées). Conservez-les
        : elles restent disponibles ici tant que votre compte existe.
        <a [routerLink]="ROUTES.compteProfil">Mes informations de facturation</a> — les factures
        déjà émises ne changent pas.
      </p>
    }
  `,
})
export default class FacturesPage implements OnInit {
  protected readonly ROUTES = ROUTES;
  private readonly billing = inject(BillingApi);
  private readonly summary = inject(AccountSummary);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly all = signal<BillingInvoice[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly downloading = signal(false);
  protected readonly pdf = invoicePdfUrl;
  protected readonly money = (cents: number) => moneyCents(cents);

  private readonly query = toSignal(
    this.route.queryParamMap.pipe(
      map((p) => Object.fromEntries(p.keys.map((k) => [k, p.get(k) ?? undefined]))),
    ),
    { initialValue: {} as Record<string, string | undefined> },
  );
  protected readonly years = computed(() => invoiceYears(this.all() ?? []));
  protected readonly filters = computed(() => filtersFromQuery(this.query(), this.years()));
  protected readonly shown = computed(() => filterInvoices(this.all() ?? [], this.filters()));
  protected readonly sum = computed(() => totals(this.shown()));
  protected readonly periodLabel = computed(() => {
    const y = this.filters().year;
    return y === null ? '(toutes années)' : `${y}`;
  });

  protected readonly columns: Column<BillingInvoice>[] = [
    { key: 'number', label: 'Numéro', value: (r) => r.number, sortable: true },
    { key: 'date', label: 'Date', value: (r) => r.issuedAt, sortable: true },
    { key: 'subject', label: 'Objet', value: (r) => r.subject ?? null },
    {
      key: 'period',
      label: 'Période',
      value: (r) =>
        r.periodStart && r.periodEnd
          ? `${dateShort(r.periodStart)} – ${dateShort(r.periodEnd)}`
          : null,
      optional: true,
    },
    {
      key: 'ht',
      label: 'HT',
      value: (r) => r.totalHtCents,
      align: 'end',
      sortable: true,
      optional: true,
    },
    { key: 'vat', label: 'TVA', value: (r) => r.totalVatCents, align: 'end', optional: true },
    { key: 'ttc', label: 'TTC', value: (r) => r.totalTtcCents, align: 'end', sortable: true },
    {
      key: 'status',
      label: 'Statut',
      value: (r) => (r.paidAt ? `Payée le ${dateShort(r.paidAt)}` : 'Émise'),
    },
    { key: 'pdf', label: 'Document', value: () => null },
  ];

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.error.set(null);
    this.billing.invoices().subscribe({
      next: (list) => {
        this.all.set(list);
        this.summary.markInvoicesSeen();
      },
      error: (err) => {
        this.error.set(authErrorMessage(err));
        this.all.set([]);
      },
    });
  }

  protected patch(params: Record<string, string | null>): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  /** Les PDF affichés, l'un après l'autre (le navigateur demande parfois d'autoriser plusieurs téléchargements). */
  protected async downloadAll(): Promise<void> {
    this.downloading.set(true);
    for (const i of this.shown()) {
      const a = document.createElement('a');
      a.href = invoicePdfUrl(i.id ?? '');
      a.download = '';
      a.click();
      await new Promise((r) => setTimeout(r, 600));
    }
    this.downloading.set(false);
  }
}
