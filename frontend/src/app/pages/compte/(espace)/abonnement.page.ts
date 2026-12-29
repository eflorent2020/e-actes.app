import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { BillingApi } from '../../../api/billing.api';
import type { AccountProduct, BillingSubscription } from '../../../api/types';
import { authErrorMessage, hasCode } from '../../../auth/auth-errors';
import { ROUTES } from '../../../routes';
import { AccountSummary } from '../../../state/account-summary';
import { poll } from '../../../state/poll';
import { EaAlert } from '../../../ui/alert';
import { EaCheckoutFlow } from '../../../ui/checkout-flow';
import { EaTestPayments } from '../../../ui/test-payments';
import { EaConfirmDialog } from '../../../ui/confirm-dialog';
import {
  EaDate,
  EaMoney,
  EaStatusBadge,
  EaTimeline,
  type TimelineEvent,
} from '../../../ui/data/display';
import { EaIcon } from '../../../ui/icon';
import { EaError, EaNotice, EaSkeleton } from '../../../ui/states';
import {
  baseOffers,
  changeEffect,
  ineligibleText,
  mainPrice,
  subscriptionLive,
} from '../billing/subscription.logic';

export const routeMeta: RouteMeta = {
  title: 'Abonnement · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Votre offre alex-app.fr, l’essai et le changement de niveau.',
    },
  ],
};

/**
 * Abonnement (SPEC-10-espace-client.md §3) : sans abonnement, les deux offres ; avec, l'offre, la période, le
 * changement de niveau (effet dit avant confirmation), le portail du prestataire, les droits. Retour de paiement
 * `?abonnement=` : l'écran attend l'état du serveur avant d'accueillir ; `?annule=1` : rien n'a été prélevé.
 */
@Component({
  selector: 'ea-compte-abonnement',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EaTestPayments,
    RouterLink,
    EaAlert,
    EaCheckoutFlow,
    EaConfirmDialog,
    EaDate,
    EaMoney,
    EaStatusBadge,
    EaTimeline,
    EaIcon,
    EaSkeleton,
    EaError,
    EaNotice,
  ],
  template: `
    @if (annule()) {
      <ea-alert kind="info">
        Paiement interrompu : rien n’a été prélevé. Vous pouvez reprendre quand vous voulez.
      </ea-alert>
    }
    @switch (returnState()) {
      @case ('waiting') {
        <ea-alert kind="info">Nous attendons la confirmation de votre banque…</ea-alert>
      }
      @case ('late') {
        <ea-alert kind="info">
          Paiement en cours de confirmation : nous vous écrivons dès qu’il est confirmé. Votre offre
          s’affichera ici à ce moment-là.
        </ea-alert>
      }
      @case ('welcome') {
        <section class="welcome" aria-labelledby="welcome-title">
          <h2 id="welcome-title">Bienvenue ! Votre offre est active.</h2>
          <ol>
            <li><a [routerLink]="ROUTES.demarrer">Relier Obsidian à votre compte</a></li>
            <li>
              <a [routerLink]="ROUTES.compteAssistantIa" fragment="copilot"
                >Configurer l’assistant IA</a
              >
              (avec l’offre IA)
            </li>
          </ol>
        </section>
      }
    }

    @if (disabled()) {
      <ea-notice>
        Les souscriptions ouvrent bientôt : rien n’est à faire pour l’instant, votre compte reste
        utilisable.
      </ea-notice>
    }

    @if (buying(); as offer) {
      <ea-checkout-flow
        [product]="offer"
        [trial]="!subscription() && essai() !== '0'"
        (cancelled)="buying.set(null)"
      />
      @if (testMode()) {
        <ea-test-payments class="test-payments" />
      }
    } @else if (summary.subscriptions().value === null && !summary.subscriptions().failed) {
      <ea-skeleton [lines]="5" label="Chargement de votre abonnement…" />
    } @else if (summary.subscriptions().failed) {
      <ea-error message="Votre abonnement n’a pas pu être chargé." (retry)="summary.reload()" />
    } @else if (subscription(); as s) {
      <!-- Avec abonnement -->
      <section class="settings-block" aria-labelledby="offer-title">
        <h2 id="offer-title">{{ s.product }} <ea-status-badge [status]="s.status ?? ''" /></h2>
        <p class="field__hint">{{ currentDescription() }}</p>
        @if (s.status === 'TRIALING' && s.trialEnd) {
          <p>
            Essai gratuit jusqu’au
            <strong><ea-date [value]="s.trialEnd" mode="short" /></strong> ({{ trialLeft() }}) —
            aucun prélèvement avant.
          </p>
        } @else if (s.status === 'PAST_DUE') {
          <ea-alert kind="error">
            <p>
              Échéance impayée.
              @if (s.graceUntil) {
                Votre accès est maintenu jusqu’au <ea-date [value]="s.graceUntil" mode="short" />.
              }
              Mettez à jour votre carte depuis « Gérer ma carte et ma résiliation ».
            </p>
          </ea-alert>
        } @else if (s.currentPeriodEnd) {
          <p>
            @if (s.cancelAtPeriodEnd) {
              Résiliation programmée : l’offre prend fin le
              <strong><ea-date [value]="s.currentPeriodEnd" mode="short" /></strong>.
            } @else {
              Prochain prélèvement le
              <strong><ea-date [value]="s.currentPeriodEnd" mode="short" /></strong> :
              <ea-money [value]="s.amountTtcCents ?? 0" tax="TTC" />
              (<ea-money [value]="s.amountHtCents ?? 0" tax="HT" />).
            }
          </p>
        }
        @if (s.paymentProcessing) {
          <p class="field__hint">Un prélèvement SEPA est en cours de confirmation.</p>
        }
        @if (s.pendingProduct && s.pendingChangeAt) {
          <ea-alert kind="info">
            <p>
              Passage à « {{ s.pendingProduct }} » le
              <ea-date [value]="s.pendingChangeAt" mode="short" />.
            </p>
            <button type="button" class="linklike" (click)="cancelChange(s)">
              Annuler ce changement
            </button>
          </ea-alert>
        }
        @if (actionError(); as message) {
          <ea-alert kind="error">{{ message }}</ea-alert>
        }
        <p class="secret-once__actions">
          <button
            type="button"
            class="btn btn--secondary btn--sm"
            [disabled]="busy()"
            (click)="portal()"
          >
            <ea-icon name="external" [size]="14" /> Gérer ma carte et ma résiliation
          </button>
        </p>
      </section>

      @if (otherOffers().length) {
        <section class="settings-block" aria-labelledby="change-title">
          <h2 id="change-title">Changer d’offre</h2>
          <div class="offers">
            @for (o of otherOffers(); track o.product?.code) {
              <article class="offer">
                <h3>{{ o.product?.displayName }}</h3>
                <p class="field__hint">{{ o.product?.description }}</p>
                @if (priceOf(o); as p) {
                  <p>
                    <strong><ea-money [value]="p.amountHtCents ?? 0" tax="HT" /></strong> ·
                    <ea-money [value]="p.amountTtcCents ?? 0" tax="TTC" /> par mois
                  </p>
                }
                <p class="field__hint">{{ effect(s, o).text }}</p>
                <button
                  type="button"
                  class="btn btn--primary btn--sm"
                  [disabled]="busy() || disabled()"
                  (click)="changing.set(o)"
                >
                  {{ effect(s, o).button }}
                </button>
              </article>
            }
          </div>
        </section>
      }

      <section class="settings-block" aria-labelledby="rights-title">
        <h2 id="rights-title">Vos droits</h2>
        @if (rights().length) {
          <ul class="docs" role="list">
            @for (r of rights(); track r.id) {
              <li>
                <span class="docs__name">{{ roleLabel(r.role ?? '') }}</span>
                <span class="docs__meta">
                  {{
                    r.source === 'ADMIN' ? 'accès offert par alex-app.fr' : 'par votre abonnement'
                  }}
                  @if (r.validUntil) {
                    · jusqu’au <ea-date [value]="r.validUntil" mode="short" />
                  }
                </span>
              </li>
            }
          </ul>
        } @else {
          <p class="field__hint">Aucun droit en cours.</p>
        }
      </section>

      <section class="settings-block" aria-labelledby="history-title">
        <h2 id="history-title">Historique</h2>
        <ea-timeline [events]="history()" />
      </section>
    } @else {
      <!-- Sans abonnement -->
      <p>
        Choisissez votre offre : 30 jours d’essai gratuit, sans engagement. Tout le détail sur
        <a [routerLink]="ROUTES.tarifs">la page des offres</a>.
      </p>
      @if (productsError(); as message) {
        <ea-error [message]="message" (retry)="loadProducts()" />
      }
      <div class="offers">
        @for (o of offers(); track o.product?.code) {
          <article class="offer">
            <h3>{{ o.product?.displayName }}</h3>
            <p class="field__hint">{{ o.product?.description }}</p>
            @if (priceOf(o); as p) {
              <p>
                <strong><ea-money [value]="p.amountHtCents ?? 0" tax="HT" /></strong> ·
                <ea-money [value]="p.amountTtcCents ?? 0" tax="TTC" /> par mois
              </p>
            }
            @if (o.eligible) {
              <button
                type="button"
                class="btn btn--primary btn--sm"
                [disabled]="disabled()"
                (click)="buying.set(o)"
              >
                {{
                  (priceOf(o)?.trialDays ?? 0) > 0
                    ? 'Essayer ' + priceOf(o)?.trialDays + ' jours'
                    : 'Souscrire'
                }}
              </button>
            } @else {
              <p class="field__hint">{{ ineligible(o.reason) }}</p>
            }
          </article>
        }
      </div>
      @if (testMode()) {
        <ea-test-payments class="test-payments" />
      }
    }

    @if (changing(); as target) {
      @if (subscription(); as s) {
        <ea-confirm-dialog
          [title]="'Passer à ' + target.product?.displayName + ' ?'"
          [confirmLabel]="effect(s, target).button"
          [danger]="false"
          [open]="true"
          [busy]="busy()"
          (confirmed)="change(s, target)"
          (cancelled)="changing.set(null)"
        >
          <p>{{ effect(s, target).text }}</p>
        </ea-confirm-dialog>
      }
    }
  `,
})
export default class AbonnementPage implements OnInit {
  protected readonly ROUTES = ROUTES;
  /** ?abonnement=<id> : retour du prestataire après une souscription ; ?annule=1 : paiement interrompu. */
  readonly abonnement = input<string>('');
  readonly annule = input<string>('');
  /** ?offre=<code>&essai=0|1 : l'offre choisie sur /tarifs, dont le parcours s'ouvre directement. */
  readonly offre = input<string>('');
  readonly essai = input<string>('');

  protected readonly summary = inject(AccountSummary);
  private readonly billing = inject(BillingApi);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly products = signal<AccountProduct[] | null>(null);
  protected readonly productsError = signal<string | null>(null);
  protected readonly disabled = signal(false);
  /** Testeur de la facturation : paiements sur le canal de test. */
  protected readonly testMode = signal(false);
  protected readonly buying = signal<AccountProduct | null>(null);
  protected readonly changing = signal<AccountProduct | null>(null);
  protected readonly busy = signal(false);
  protected readonly actionError = signal<string | null>(null);
  protected readonly returnState = signal<'none' | 'waiting' | 'late' | 'welcome'>('none');

  protected readonly subscription = this.summary.subscription;
  protected readonly offers = computed(() => baseOffers(this.products()));
  /** Les autres offres, sauf celle déjà programmée (son annulation se fait sur le bandeau du changement). */
  protected readonly otherOffers = computed(() => {
    const s = this.subscription();
    return this.offers().filter(
      (o) => o.product?.code !== s?.productCode && o.product?.displayName !== s?.pendingProduct,
    );
  });
  protected readonly currentDescription = computed(
    () =>
      this.offers().find((o) => o.product?.code === this.subscription()?.productCode)?.product
        ?.description ?? '',
  );
  protected readonly rights = computed(() =>
    (this.summary.entitlements().value ?? []).filter((e) => !e.endedAt),
  );
  protected readonly trialLeft = computed(() => {
    const end = this.subscription()?.trialEnd;
    if (!end) return '';
    const days = Math.max(0, Math.ceil((Date.parse(end) - Date.now()) / 86_400_000));
    return days > 1
      ? `encore ${days} jours`
      : days === 1
        ? 'dernier jour'
        : 'se termine aujourd’hui';
  });
  protected readonly history = computed<TimelineEvent[]>(() => {
    const s = this.subscription();
    if (!s) return [];
    const events: TimelineEvent[] = [];
    if (s.pendingChangeAt && s.pendingProduct) {
      events.push({ at: s.pendingChangeAt, title: `Passage prévu à ${s.pendingProduct}` });
    }
    if (s.currentPeriodEnd) {
      events.push({
        at: s.currentPeriodEnd,
        title: s.cancelAtPeriodEnd ? 'Fin de l’offre' : 'Prochaine échéance',
      });
    }
    if (s.trialEnd) events.push({ at: s.trialEnd, title: 'Fin de l’essai gratuit' });
    if (s.currentPeriodStart)
      events.push({ at: s.currentPeriodStart, title: 'Début de la période en cours' });
    return events.sort((a, b) => b.at.localeCompare(a.at));
  });

  protected readonly priceOf = mainPrice;
  protected readonly ineligible = ineligibleText;
  protected effect(s: BillingSubscription, o: AccountProduct) {
    return changeEffect(s, o, Date.now());
  }

  ngOnInit(): void {
    this.loadProducts();
    const id = this.abonnement();
    if (!id) return;
    this.returnState.set('waiting');
    poll(
      () => this.billing.subscriptions(),
      (subs) => subscriptionLive(subs, id),
      { intervalMs: 2000, maxMs: 60_000 },
    )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((tick) => {
        if (tick.done) {
          this.returnState.set('welcome');
          this.summary.reload();
        } else if (tick.timedOut) {
          this.returnState.set('late');
        }
      });
  }

  protected loadProducts(): void {
    this.productsError.set(null);
    // Paiements fermés (GET /billing/status) : le bandeau d'attente, aucun parcours d'achat ouvert.
    this.billing.accountStatus().subscribe({
      next: (s) => {
        this.testMode.set(s.testMode);
        if (s.paymentsOpen) return;
        this.disabled.set(true);
        this.buying.set(null);
      },
      error: () => undefined,
    });
    this.billing.products().subscribe({
      next: (list) => {
        this.products.set(list);
        // Offre choisie sur /tarifs : son parcours s'ouvre, s'il n'y a pas déjà d'abonnement.
        const chosen = list.find((p) => p.product?.code === this.offre() && p.eligible);
        if (chosen && !this.subscription() && !this.disabled()) this.buying.set(chosen);
      },
      error: (err) => {
        this.products.set([]);
        if (hasCode(err, 'BILLING_DISABLED') || hasCode(err, 'BILLING_NOT_CONFIGURED'))
          this.disabled.set(true);
        else this.productsError.set(authErrorMessage(err));
      },
    });
  }

  protected change(s: BillingSubscription, target: AccountProduct): void {
    const price = mainPrice(target);
    if (!price?.id || !s.id) return;
    this.busy.set(true);
    this.actionError.set(null);
    this.billing.changeLevel(s.id, price.id).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.changing.set(null);
        this.summary.reload();
        if (r.effective === 'NOW' && s.status !== 'TRIALING') this.waitForUpgrade(s.id!, target);
      },
      error: (err) => {
        this.busy.set(false);
        this.changing.set(null);
        this.actionError.set(authErrorMessage(err));
      },
    });
  }

  /** Montée : l'offre change à la confirmation du paiement du prorata (30 s d'attente visible). */
  private waitForUpgrade(id: string, target: AccountProduct): void {
    this.returnState.set('waiting');
    poll(
      () => this.billing.subscriptions(),
      (subs) => subs.some((x) => x.id === id && x.productCode === target.product?.code),
      { intervalMs: 2000, maxMs: 30_000 },
    )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((tick) => {
        if (tick.done) {
          this.returnState.set('none');
          this.summary.reload();
        } else if (tick.timedOut) {
          this.returnState.set('late');
        }
      });
  }

  protected cancelChange(s: BillingSubscription): void {
    if (!s.id) return;
    this.actionError.set(null);
    this.billing.cancelPendingChange(s.id).subscribe({
      next: () => this.summary.reload(),
      error: (err) => this.actionError.set(authErrorMessage(err)),
    });
  }

  protected portal(): void {
    this.busy.set(true);
    this.actionError.set(null);
    this.billing.portal().subscribe({
      next: (r) => {
        this.busy.set(false);
        if (r.url) window.open(r.url, '_blank', 'noopener');
      },
      error: (err) => {
        this.busy.set(false);
        this.actionError.set(authErrorMessage(err));
      },
    });
  }

  protected roleLabel(role: string): string {
    const labels: Record<string, string> = {
      CUSTOMER: 'Services du cabinet (OCR, MCP, sauvegarde)',
      LLM_ROUTER: 'Assistant IA alex-app.fr',
      BACKUP_BETA: 'Sauvegarde (bêta)',
      FREEBIE: 'Accès offert',
    };
    return labels[role] ?? role;
  }
}
