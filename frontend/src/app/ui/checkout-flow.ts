import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { BillingApi } from '../api/billing.api';
import type { AccountProduct } from '../api/types';
import { authErrorMessage, hasCode } from '../auth/auth-errors';
import { AuthService } from '../auth/auth.service';
import { TERMS_VERSION } from '../content/site';
import { ROUTES } from '../routes';
import { EaAlert } from './alert';
import { EaBillingProfileForm } from './billing-profile-form';
import { dateShort, moneyCents } from './data/format';

/**
 * Le parcours d'achat (SPEC-10-espace-client.md §3.4), partagé par l'abonnement, `/tarifs` et les recharges :
 * profil de facturation dans le flux s'il manque, récapitulatif (HT/TTC, essai, CGV), puis la page du prestataire
 * de paiement. **Rien n'est activé ici** : le retour sur le site attend l'état du serveur.
 */
@Component({
  selector: 'ea-checkout-flow',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaAlert, EaBillingProfileForm],
  template: `
    <section class="checkout" aria-labelledby="checkout-title">
      <h2 id="checkout-title">{{ name() }}</h2>
      @if (needsProfile()) {
        <p class="field__hint">
          Avant tout achat, renseignez l’identité de facturation de votre cabinet (vente entre
          professionnels) : elle figure sur vos factures. Vous reviendrez ensuite à ce
          récapitulatif.
        </p>
        <ea-billing-profile-form
          submitLabel="Enregistrer et continuer"
          (saved)="profileSaved.set(true)"
        />
      } @else {
        <dl class="checkout__recap">
          <dt>Offre</dt>
          <dd>{{ name() }}</dd>
          <dt>Prix</dt>
          <dd>
            <strong>{{ ht() }}</strong> · {{ ttc() }}{{ interval() }}
          </dd>
          @if (withTrial()) {
            <dt>Essai</dt>
            <dd>
              {{ trialDays() }} jours gratuits. Carte demandée,
              <strong>aucun prélèvement avant le {{ trialEnd() }}</strong> ; résiliable à tout
              moment pendant l’essai. Un essai par cabinet (SIREN).
            </dd>
          }
        </dl>
        @if (error(); as message) {
          <ea-alert kind="error">
            {{ message }}
            @if (profileMissing()) {
              <a [routerLink]="ROUTES.compteProfil">Compléter mon profil</a>
            }
          </ea-alert>
        }
        <label class="check">
          <input type="checkbox" [checked]="accepted()" (change)="accepted.set(!accepted())" />
          <span>
            J’ai lu et j’accepte les
            <a [routerLink]="ROUTES.conditionsGenerales" target="_blank"
              >conditions générales d’utilisation et de vente</a
            >
            et la
            <a [routerLink]="ROUTES.confidentialite">politique de confidentialité</a>.
          </span>
        </label>
        <div class="secret-once__actions">
          <button
            type="button"
            class="btn btn--primary"
            [disabled]="!accepted() || busy()"
            [class.is-loading]="busy()"
            (click)="pay()"
          >
            {{ withTrial() ? 'Commencer l’essai gratuit' : 'Payer ' + ttc() }}
          </button>
          <button type="button" class="btn btn--ghost" (click)="cancelled.emit()">Annuler</button>
        </div>
        <p class="field__hint">
          Vous allez sur la page sécurisée de notre prestataire de paiement, puis vous revenez ici.
        </p>
        @if (testMode()) {
          <p class="field__hint">
            <strong>Paiement de test</strong> (compte testeur) : carte
            <code>4242 4242 4242 4242</code>, aucun argent ne circule, facture
            <code>TEST-…</code> sans valeur.
          </p>
        }
      }
    </section>
  `,
})
export class EaCheckoutFlow {
  readonly ROUTES = ROUTES;
  readonly product = input.required<AccountProduct>();
  /** Commencer par l'essai du prix, s'il en a un. */
  readonly trial = input(true);
  readonly cancelled = output<void>();

  private readonly billing = inject(BillingApi);
  private readonly auth = inject(AuthService);

  protected readonly accepted = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly profileMissing = signal(false);
  protected readonly profileSaved = signal(false);
  /** Le compte paie sur le canal de test (testeur de la facturation). */
  protected readonly testMode = signal(false);

  private readonly price = computed(() => {
    const prices = this.product().product?.prices ?? [];
    return prices.find((p) => p.billingInterval === 'MONTH') ?? prices[0] ?? null;
  });
  protected readonly name = computed(() => this.product().product?.displayName ?? 'Offre');
  protected readonly needsProfile = computed(
    () => !this.auth.account()?.billing && !this.profileSaved(),
  );
  protected readonly trialDays = computed(() => this.price()?.trialDays ?? 0);
  protected readonly withTrial = computed(() => this.trial() && this.trialDays() > 0);
  protected readonly ht = computed(() => moneyCents(this.price()?.amountHtCents ?? 0, 'HT'));
  protected readonly ttc = computed(() => moneyCents(this.price()?.amountTtcCents ?? 0, 'TTC'));
  protected readonly interval = computed(() =>
    this.price()?.billingInterval === 'MONTH'
      ? ' par mois'
      : this.price()?.billingInterval === 'YEAR'
        ? ' par an'
        : '',
  );
  protected readonly trialEnd = computed(() =>
    dateShort(new Date(Date.now() + this.trialDays() * 86_400_000).toISOString()),
  );

  constructor() {
    this.billing.accountStatus().subscribe({
      next: (s) => this.testMode.set(s.testMode),
      error: () => undefined,
    });
    // Chaque étape (profil, récapitulatif) commence en haut du parcours, pas au bas de la page précédente.
    const host = inject(ElementRef<HTMLElement>);
    effect(() => {
      this.needsProfile();
      queueMicrotask(() =>
        (host.nativeElement as HTMLElement).scrollIntoView?.({ block: 'start' }),
      );
    });
  }

  protected pay(): void {
    const price = this.price();
    if (!price?.id) return;
    this.error.set(null);
    this.profileMissing.set(false);
    this.busy.set(true);
    this.billing.checkout(price.id, this.withTrial(), TERMS_VERSION).subscribe({
      next: (r) => {
        if (r.checkoutUrl) window.location.assign(r.checkoutUrl);
        else this.busy.set(false);
      },
      error: (err) => {
        this.busy.set(false);
        this.profileMissing.set(hasCode(err, 'BILLING_PROFILE_REQUIRED'));
        this.error.set(authErrorMessage(err));
      },
    });
  }
}
