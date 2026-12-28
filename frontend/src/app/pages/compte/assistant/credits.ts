import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';

import { BillingApi } from '../../../api/billing.api';
import { LlmApi } from '../../../api/llm.api';
import type { AccountProduct, LlmWallet } from '../../../api/types';
import { authErrorMessage } from '../../../auth/auth-errors';
import { AccountSummary } from '../../../state/account-summary';
import { EaAlert } from '../../../ui/alert';
import { EaCheckoutFlow } from '../../../ui/checkout-flow';
import { EaCellDef, EaDataTable, type Column } from '../../../ui/data/data-table';
import { EaDate, EaMoney, EaStat } from '../../../ui/data/display';
import { moneyMicros } from '../../../ui/data/format';
import { EaError, EaSkeleton } from '../../../ui/states';
import { creditOffers, mainPrice } from '../billing/subscription.logic';
import { lotSource, movementKind, nextExpiry } from './keys.logic';

type Lot = NonNullable<LlmWallet['lots']>[number];
type Movement = NonNullable<LlmWallet['movements']>[number];

/**
 * Crédits IA (SPEC-10-espace-client.md §4.3) : solde, réservé, prochaine expiration, lots, mouvements paginés,
 * règle de consommation, achat d'une recharge (parcours partagé, retour sur /compte/achats).
 */
@Component({
  selector: 'ea-ai-credits',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EaAlert,
    EaCheckoutFlow,
    EaDataTable,
    EaCellDef,
    EaDate,
    EaMoney,
    EaStat,
    EaError,
    EaSkeleton,
  ],
  template: `
    @if (wallet().failed) {
      <ea-error message="Les crédits n’ont pas pu être chargés." (retry)="summary.reload()" />
    } @else if (!wallet().value) {
      <ea-skeleton [lines]="3" label="Chargement des crédits…" />
    } @else {
      @if ((wallet().value!.available_micro_eur ?? 0) < 0) {
        <ea-alert kind="error">
          Votre solde de crédits est négatif : la consommation sur crédits achetés est suspendue.
          Contactez-nous.
        </ea-alert>
      }
      <div class="stats">
        <ea-stat
          label="Crédits achetés disponibles"
          [value]="money(wallet().value!.spendable_micro_eur ?? 0)"
        />
        <ea-stat
          label="Réservés (requêtes en cours)"
          [value]="money(wallet().value!.reserved_micro_eur ?? 0)"
        />
        @if (expiry(); as e) {
          <ea-stat label="Prochaine expiration" [value]="money(e.remaining)">
            <p class="stat__line">le <ea-date [value]="e.at" mode="short" /></p>
          </ea-stat>
        }
      </div>
      <p class="field__hint">
        Les crédits inclus dans votre offre sont utilisés d’abord, puis vos crédits achetés, les
        plus proches de leur expiration en premier.
      </p>

      @if (buying(); as offer) {
        <ea-checkout-flow [product]="offer" [trial]="false" (cancelled)="buying.set(null)" />
      } @else if (offers().length) {
        <div class="offers">
          @for (o of offers(); track o.product?.code) {
            <article class="offer">
              <h3>{{ o.product?.displayName }}</h3>
              <p class="field__hint">{{ o.product?.description }}</p>
              @if (price(o); as p) {
                <p>
                  <strong><ea-money [value]="p.amountHtCents ?? 0" tax="HT" /></strong> ·
                  <ea-money [value]="p.amountTtcCents ?? 0" tax="TTC" />
                </p>
              }
              <button
                type="button"
                class="btn btn--primary btn--sm"
                [disabled]="!o.eligible"
                (click)="buying.set(o)"
              >
                Acheter
              </button>
            </article>
          }
        </div>
      }

      <h3 class="section-title">Lots</h3>
      <ea-data-table
        caption="Lots de crédits"
        [columns]="lotColumns"
        [rows]="wallet().value!.lots ?? []"
        emptyText="Aucun lot de crédits."
      >
        <ng-template eaCell="credits" let-row
          ><ea-money [value]="row.credits_micro_eur" unit="micros"
        /></ng-template>
        <ng-template eaCell="remaining" let-row>
          <ea-money [value]="row.remaining_micro_eur" unit="micros" />
          @if (row.frozen) {
            <span
              class="badge badge--warn"
              title="Un litige est ouvert sur le paiement de ce lot : ses crédits sont gelés jusqu’à sa résolution."
              >gelé (litige)</span
            >
          }
        </ng-template>
        <ng-template eaCell="expires" let-row
          ><ea-date [value]="row.expires_at" mode="short"
        /></ng-template>
      </ea-data-table>

      <h3 class="section-title">Mouvements</h3>
      <ea-data-table
        caption="Mouvements de crédits"
        [columns]="movementColumns"
        [rows]="movements()"
        emptyText="Aucun mouvement."
      >
        <ng-template eaCell="at" let-row
          ><ea-date [value]="row.created_at" mode="detail"
        /></ng-template>
        <ng-template eaCell="amount" let-row>
          <span class="num">{{ signed(row.amount_micro_eur) }}</span>
        </ng-template>
      </ea-data-table>
      @if (cursor()) {
        <p>
          <button
            type="button"
            class="btn btn--secondary btn--sm"
            [disabled]="loadingMore()"
            (click)="more()"
          >
            Charger plus
          </button>
        </p>
      }
      @if (moreError(); as message) {
        <ea-alert kind="error">{{ message }}</ea-alert>
      }
    }
  `,
})
export class EaAiCredits implements OnInit {
  protected readonly summary = inject(AccountSummary);
  private readonly llm = inject(LlmApi);
  private readonly billing = inject(BillingApi);

  protected readonly wallet = this.summary.wallet;
  protected readonly products = signal<AccountProduct[]>([]);
  protected readonly buying = signal<AccountProduct | null>(null);
  protected readonly extra = signal<Movement[]>([]);
  protected readonly nextCursor = signal<number | null | undefined>(undefined);
  protected readonly loadingMore = signal(false);
  protected readonly moreError = signal<string | null>(null);

  protected readonly money = (m: number) => moneyMicros(m);
  protected readonly price = mainPrice;
  protected readonly offers = computed(() => creditOffers(this.products()));
  protected readonly expiry = computed(() => nextExpiry(this.wallet().value));
  protected readonly movements = computed(() => [
    ...(this.wallet().value?.movements ?? []),
    ...this.extra(),
  ]);
  protected readonly cursor = computed(() =>
    this.nextCursor() === undefined
      ? (this.wallet().value?.next_cursor ?? null)
      : this.nextCursor(),
  );

  protected readonly lotColumns: Column<Lot>[] = [
    { key: 'source', label: 'Origine', value: (r) => lotSource(r.source) },
    { key: 'credits', label: 'Crédits', value: (r) => r.credits_micro_eur ?? 0, align: 'end' },
    { key: 'remaining', label: 'Restant', value: (r) => r.remaining_micro_eur ?? 0, align: 'end' },
    { key: 'expires', label: 'Expire le', value: (r) => r.expires_at ?? null },
  ];

  protected readonly movementColumns: Column<Movement>[] = [
    { key: 'at', label: 'Date', value: (r) => r.created_at ?? null },
    { key: 'kind', label: 'Type', value: (r) => movementKind(r.kind) },
    { key: 'amount', label: 'Montant', value: (r) => r.amount_micro_eur ?? 0, align: 'end' },
    { key: 'reason', label: 'Motif', value: (r) => r.reason ?? null, optional: true },
  ];

  ngOnInit(): void {
    this.billing
      .products()
      .subscribe({ next: (list) => this.products.set(list), error: () => undefined });
  }

  protected signed(micros: number): string {
    const text = moneyMicros(Math.abs(micros));
    return micros > 0 ? `+${text}` : micros < 0 ? `−${text}` : text;
  }

  protected more(): void {
    const cursor = this.cursor();
    if (cursor == null) return;
    this.loadingMore.set(true);
    this.moreError.set(null);
    this.llm.wallet(cursor).subscribe({
      next: (w) => {
        this.loadingMore.set(false);
        this.extra.update((list) => [...list, ...(w.movements ?? [])]);
        this.nextCursor.set(w.next_cursor ?? null);
      },
      error: (err) => {
        this.loadingMore.set(false);
        this.moreError.set(authErrorMessage(err));
      },
    });
  }
}
