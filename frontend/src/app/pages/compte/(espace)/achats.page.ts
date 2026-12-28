import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { BillingApi, invoicePdfUrl } from '../../../api/billing.api';
import type { BillingOrder } from '../../../api/types';
import { authErrorMessage } from '../../../auth/auth-errors';
import { ROUTES } from '../../../routes';
import { AccountSummary } from '../../../state/account-summary';
import { poll } from '../../../state/poll';
import { EaAlert } from '../../../ui/alert';
import { EaCellDef, EaDataTable, type Column } from '../../../ui/data/data-table';
import { EaDate, EaMoney, EaStatusBadge } from '../../../ui/data/display';
import { EaIcon } from '../../../ui/icon';
import { EaEmpty, EaError, EaSkeleton } from '../../../ui/states';
import { orderReturnText, orderSettled } from '../billing/invoices.logic';

export const routeMeta: RouteMeta = {
  title: 'Achats · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Vos achats ponctuels sur alex-app.fr (recharges de crédits IA).',
    },
  ],
};

/**
 * Achats ponctuels (SPEC-10-espace-client.md §5.2) et **retour de paiement** `?commande=` : l'écran attend
 * l'état du serveur (polling, 60 s) et ne dit jamais « payé » avant lui (CONCEPTION-facturation.md §F1).
 */
@Component({
  selector: 'ea-compte-achats',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    EaAlert,
    EaDataTable,
    EaCellDef,
    EaDate,
    EaMoney,
    EaStatusBadge,
    EaIcon,
    EaSkeleton,
    EaError,
    EaEmpty,
  ],
  template: `
    @if (commande()) {
      @if (returnText(); as r) {
        <ea-alert [kind]="r.kind">
          <p>{{ r.text }}</p>
          @if (returned()?.invoiceId; as invoice) {
            <p class="alert__note">
              <a [href]="pdf(invoice)" download>Télécharger la facture</a> ·
              <a [routerLink]="ROUTES.compteAssistantIa" fragment="credits">Voir mes crédits</a>
            </p>
          }
        </ea-alert>
      }
    }

    @if (orders() === null) {
      <ea-skeleton [lines]="4" label="Chargement des achats…" />
    } @else if (error(); as message) {
      <ea-error [message]="message" (retry)="load()" />
    } @else if (!orders()!.length) {
      <ea-empty title="Aucun achat pour l’instant" icon="tag">
        <p>
          Les recharges de crédits IA s’achètent depuis
          <a [routerLink]="ROUTES.compteAssistantIa" fragment="credits">l’assistant IA</a>.
        </p>
      </ea-empty>
    } @else {
      <ea-data-table caption="Commandes" [columns]="columns" [rows]="orders()!" [localSort]="true">
        <ng-template eaCell="status" let-row><ea-status-badge [status]="row.status" /></ng-template>
        <ng-template eaCell="date" let-row
          ><ea-date [value]="row.createdAt" mode="short"
        /></ng-template>
        <ng-template eaCell="total" let-row
          ><ea-money [value]="row.totalCents" tax="TTC"
        /></ng-template>
        <ng-template eaCell="invoice" let-row>
          @if (row.invoiceId) {
            <a class="btn btn--ghost btn--sm" [href]="pdf(row.invoiceId)" download>
              <ea-icon name="download" [size]="14" /> Facture
            </a>
          }
        </ng-template>
      </ea-data-table>
    }
  `,
})
export default class AchatsPage implements OnInit {
  protected readonly ROUTES = ROUTES;
  /** ?commande=<id> : le retour du prestataire de paiement après un achat. */
  readonly commande = input<string>('');

  private readonly billing = inject(BillingApi);
  private readonly summary = inject(AccountSummary);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly orders = signal<BillingOrder[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly returned = signal<BillingOrder | null>(null);
  protected readonly returnText = signal<{ kind: 'ok' | 'info' | 'error'; text: string } | null>(
    null,
  );
  protected readonly pdf = invoicePdfUrl;

  protected readonly columns: Column<BillingOrder>[] = [
    { key: 'product', label: 'Produit', value: (r) => r.product, sortable: true },
    { key: 'date', label: 'Date', value: (r) => r.createdAt, sortable: true },
    { key: 'total', label: 'Montant', value: (r) => r.totalCents, align: 'end', sortable: true },
    { key: 'status', label: 'Statut', value: (r) => r.status, sortable: true },
    { key: 'invoice', label: 'Facture', value: () => null },
  ];

  ngOnInit(): void {
    this.load();
    const id = this.commande();
    if (!id) return;
    this.returnText.set(orderReturnText(null, false));
    poll(() => this.billing.order(id), orderSettled, { intervalMs: 2000, maxMs: 60_000 })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (tick) => {
          this.returned.set(tick.value);
          this.returnText.set(orderReturnText(tick.value, tick.timedOut));
          if (tick.done) {
            this.load();
            this.summary.reload();
          }
        },
        error: (err) => this.returnText.set({ kind: 'error', text: authErrorMessage(err) }),
      });
  }

  protected load(): void {
    this.error.set(null);
    this.billing.orders().subscribe({
      next: (list) => this.orders.set(list),
      error: (err) => {
        this.error.set(authErrorMessage(err));
        this.orders.set([]);
      },
    });
  }
}
