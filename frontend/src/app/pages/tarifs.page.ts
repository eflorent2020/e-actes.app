import {
  ChangeDetectionStrategy,
  Component,
  PLATFORM_ID,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { BillingApi } from '../api/billing.api';
import type { PublicProduct } from '../api/types';
import { AuthService } from '../auth/auth.service';
import { pageMeta } from '../content/page-meta';
import { CATALOG_SNAPSHOT, OFFER_FEATURES } from '../content/tarifs';
import { ROUTES } from '../routes';
import { EaIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { EaMoney } from '../ui/data/display';
import { EaTestPayments } from '../ui/test-payments';

const TITLE = 'Tarifs · alex-app.fr';
const DESCRIPTION =
  'Tarifs d’alex-app.fr pour les cabinets d’avocats : OCR, outils juridiques, sauvegarde chiffrée et assistant IA, dès 19 € HT par mois. 90 jours d’essai gratuit.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.tarifs),
};

/**
 * Page de vente (SPEC-10-espace-client.md §10) : deux offres de la famille BASE, l'offre IA en avant, prix HT en
 * grand (clientèle professionnelle) et TTC dessous, recharge de crédits, FAQ. Pré-rendue avec une copie du
 * catalogue, rafraîchie au chargement. Paiements fermés : « Être prévenu de l'ouverture » au lieu de souscrire.
 */
@Component({
  selector: 'ea-tarifs',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, PageHero, EaIcon, EaMoney, EaTestPayments],
  template: `
    <ea-page-hero eyebrow="Offres">
      <span heading>Le cabinet équipé, <em>essai gratuit de 90 jours</em></span>
      <span lede>
        Vos dossiers restent sur votre ordinateur. L’abonnement ouvre les services en ligne :
        lecture des pièces scannées, outils juridiques de l’assistant, sauvegarde chiffrée et, si
        vous le souhaitez, des crédits d’IA sans compte chez un fournisseur.
      </span>
    </ea-page-hero>

    <section class="section section--tight">
      <div class="wrap">
        @if (testMode()) {
          <ea-test-payments />
        }
        <label class="check offers-trial">
          <input type="checkbox" [checked]="trial()" (change)="trial.set(!trial())" />
          <span
            >Commencer par l’essai gratuit de 90 jours (carte demandée, aucun prélèvement pendant
            l’essai)</span
          >
        </label>

        <div class="offers offers--sale">
          @for (p of base(); track p.code) {
            <article class="offer" [class.offer--featured]="p.tier === 2">
              @if (p.tier === 2) {
                <p class="badge badge--info">Recommandée</p>
              }
              <h2>{{ p.displayName }}</h2>
              @if (price(p); as pr) {
                <p class="offer__price">
                  <strong><ea-money [value]="pr.amountHtCents ?? 0" tax="HT" /></strong>
                  <span>par mois</span>
                </p>
                <p class="field__hint">
                  <ea-money [value]="pr.amountTtcCents ?? 0" tax="TTC" /> par mois
                </p>
              }
              <ul class="offer__features" role="list">
                @for (f of features(p.code ?? ''); track f) {
                  <li><ea-icon name="check" [size]="14" /> {{ f }}</li>
                }
              </ul>
              @if (!paymentsOpen()) {
                <a class="btn btn--secondary" [routerLink]="ROUTES.inscription"
                  >Être prévenu de l’ouverture</a
                >
              } @else if (auth.account()) {
                <a
                  class="btn btn--primary"
                  [routerLink]="ROUTES.compteAbonnement"
                  [queryParams]="{ offre: p.code, essai: trial() ? 1 : 0 }"
                >
                  {{ trial() ? 'Essayer 90 jours' : 'Souscrire' }}
                </a>
              } @else {
                <a class="btn btn--primary" [routerLink]="ROUTES.inscription">Créer mon compte</a>
                <p class="field__hint">
                  Déjà un compte ?
                  <a
                    [routerLink]="ROUTES.connexion"
                    [queryParams]="{ retour: '/compte/abonnement?offre=' + p.code }"
                    >Se connecter</a
                  >
                </p>
              }
            </article>
          }
        </div>

        @if (credits(); as c) {
          <article class="offer offer--wide">
            <h2>{{ c.displayName }}</h2>
            <p>{{ c.description }} Réservée à l’offre avec IA, en complément des crédits inclus.</p>
            @if (price(c); as pr) {
              <p>
                <strong><ea-money [value]="pr.amountHtCents ?? 0" tax="HT" /></strong> ·
                <ea-money [value]="pr.amountTtcCents ?? 0" tax="TTC" />
              </p>
            }
          </article>
        }

        @if (!paymentsOpen()) {
          <p class="field__hint">
            Les souscriptions ouvrent très bientôt. Créez votre compte dès maintenant : nous vous
            écrivons à l’ouverture.
          </p>
        }

        <h2 class="section-title">Questions fréquentes</h2>
        <div class="faq">
          <details>
            <summary>Pourquoi une carte pour l’essai ?</summary>
            <p>
              Pour que votre offre continue sans interruption à la fin de l’essai. Rien n’est
              prélevé pendant 90 jours, et vous pouvez résilier à tout moment avant. Un essai par
              cabinet (SIREN).
            </p>
          </details>
          <details>
            <summary>Comment résilier ?</summary>
            <p>
              Depuis votre compte, « Abonnement », puis « Gérer ma carte et ma résiliation ».
              L’offre reste active jusqu’à la fin de la période payée.
            </p>
          </details>
          <details>
            <summary>Où vont mes données ?</summary>
            <p>
              Vos dossiers restent sur votre ordinateur. Le service est hébergé en France ; la
              sauvegarde est chiffrée sur vos postes avant d’être envoyée : nous ne pouvons pas la
              lire.
              <a [routerLink]="ROUTES.securite">Ce qui sort du poste</a>.
            </p>
          </details>
          <details>
            <summary>Dans quels pays tournent les modèles d’IA ?</summary>
            <p>
              Chaque modèle affiche sa zone (Europe, États-Unis…) dans votre compte, avant que vous
              ne l’utilisiez. L’assistant ne travaille que sur des copies anonymisées.
            </p>
          </details>
          <details>
            <summary>Et mes sauvegardes si je résilie ?</summary>
            <p>Elles sont conservées 30 jours après la fin de l’abonnement, puis effacées.</p>
          </details>
          <details>
            <summary>Quelles factures ?</summary>
            <p>
              Des factures électroniques Factur-X, au nom de votre cabinet, disponibles dans votre
              compte et envoyées par email.
            </p>
          </details>
        </div>
      </div>
    </section>
  `,
})
export default class OffresPage {
  protected readonly ROUTES = ROUTES;
  protected readonly auth = inject(AuthService);
  private readonly billing = inject(BillingApi);

  protected readonly catalog = signal<PublicProduct[]>(CATALOG_SNAPSHOT);
  protected readonly paymentsOpen = signal(true);
  /** Le compte connecté est testeur de la facturation : il paie sur le canal de test. */
  protected readonly testMode = signal(false);
  protected readonly trial = signal(true);

  protected readonly base = computed(() =>
    this.catalog()
      .filter((p) => p.family === 'BASE' && p.kind === 'SUBSCRIPTION')
      .sort((a, b) => (a.tier ?? 0) - (b.tier ?? 0)),
  );
  protected readonly credits = computed(
    () => this.catalog().find((p) => p.family === 'LLM_CREDITS') ?? null,
  );

  constructor() {
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    // Les prix à jour viennent de l'API ; la copie pré-rendue reste affichée si elle ne répond pas.
    this.billing
      .catalog()
      .subscribe({ next: (list) => list.length && this.catalog.set(list), error: () => undefined });
    // L'état des paiements de ce compte une fois connecté (un testeur paie en test), sinon celui du site.
    effect(() => {
      const account = this.auth.account();
      untracked(() =>
        (account ? this.billing.accountStatus() : this.billing.status()).subscribe({
          next: (s) => {
            this.paymentsOpen.set(s.paymentsOpen);
            this.testMode.set(s.testMode);
          },
          error: () => undefined,
        }),
      );
    });
  }

  protected price(p: PublicProduct) {
    return p.prices?.find((x) => x.billingInterval === 'MONTH') ?? p.prices?.[0] ?? null;
  }

  protected features(code: string): string[] {
    return OFFER_FEATURES[code] ?? [];
  }
}
