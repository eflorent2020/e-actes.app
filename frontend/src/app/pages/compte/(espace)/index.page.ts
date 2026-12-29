import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  PLATFORM_ID,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { AccountApi } from '../../../api/account.api';
import { invoicePdfUrl } from '../../../api/billing.api';
import type { Device } from '../../../api/types';
import { bytes, liveDevices } from '../../../auth/backup';
import { AuthService } from '../../../auth/auth.service';
import { ROUTES } from '../../../routes';
import { landingTab, withinAccount } from '../landing';
import { AccountSummary } from '../../../state/account-summary';
import { creditsSentence } from '../../../state/account-summary.logic';
import { EaGauge } from '../../../ui/charts/svg-charts';
import { EaDate, EaMoney, EaStat, EaStatusBadge } from '../../../ui/data/display';
import { EaIcon } from '../../../ui/icon';
import { EaError, EaSkeleton } from '../../../ui/states';

export const routeMeta: RouteMeta = {
  title: 'Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Votre compte alex-app.fr : offre, assistant IA, sauvegarde, appareils et derniers documents.',
    },
  ],
};

/**
 * Vue d'ensemble (SPEC-10-espace-client.md §2) : en un regard, savoir si tout va bien et quoi faire. Bandeau des
 * actions par gravité, quatre tuiles qui chargent et échouent chacune de leur côté, derniers documents.
 */
@Component({
  selector: 'ea-compte-vue',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    EaIcon,
    EaStat,
    EaGauge,
    EaStatusBadge,
    EaMoney,
    EaDate,
    EaSkeleton,
    EaError,
  ],
  template: `
    @if (summary.actions().length) {
      <ul class="actions" role="list" aria-label="À faire">
        @for (a of summary.actions(); track a.id) {
          <li [class]="'actions__item actions__item--' + a.severity">
            <ea-icon [name]="a.severity === 'info' ? 'info' : 'alert'" [size]="16" />
            <span>{{ a.text }}</span>
            <a
              class="btn btn--secondary btn--sm"
              [routerLink]="path(a.link)"
              [fragment]="fragment(a.link)"
            >
              {{ a.label }}
            </a>
          </li>
        }
      </ul>
    }

    <div class="stats">
      <!-- Offre -->
      @if (!summary.loaded()) {
        <ea-skeleton [lines]="3" label="Chargement de l’offre…" />
      } @else if (summary.subscriptions().failed) {
        <ea-error message="L’offre n’a pas pu être chargée." (retry)="summary.reload()" />
      } @else {
        <ea-stat label="Offre" [value]="summary.subscription()?.product ?? 'Sans abonnement'">
          @if (summary.subscription(); as s) {
            <p class="stat__line"><ea-status-badge [status]="s.status ?? ''" /></p>
            <p class="stat__line">
              @if (s.status === 'TRIALING' && s.trialEnd) {
                Essai gratuit jusqu’au <ea-date [value]="s.trialEnd" mode="short" />
              } @else if (s.currentPeriodEnd) {
                Prochaine échéance le <ea-date [value]="s.currentPeriodEnd" mode="short" /> ·
                <ea-money [value]="s.amountTtcCents ?? 0" tax="TTC" />
              }
            </p>
          } @else {
            <p class="stat__line"><a [routerLink]="ROUTES.tarifs">Découvrir les offres</a></p>
          }
        </ea-stat>
      }

      <!-- Assistant IA -->
      @if (!summary.loaded()) {
        <ea-skeleton [lines]="3" label="Chargement de l’assistant IA…" />
      } @else if (summary.usage().failed || summary.wallet().failed) {
        <ea-error
          message="La consommation IA n’a pas pu être chargée."
          (retry)="summary.reload()"
        />
      } @else {
        <div class="stat">
          <p class="stat__label">Assistant IA</p>
          @if (summary.hasAi()) {
            <ea-gauge
              [used]="aiUsed()"
              [included]="aiIncluded()"
              [wallet]="summary.credits().walletLeft"
              text="de l’inclus du mois consommés"
            />
            <p class="stat__line">{{ creditsText() }}</p>
          } @else {
            <p class="stat__line">Avec votre propre clé (sans frais alex-app.fr).</p>
          }
          <p class="stat__line"><a [routerLink]="ROUTES.compteAssistantIa">Détail</a></p>
        </div>
      }

      <!-- Sauvegarde -->
      @if (!summary.loaded()) {
        <ea-skeleton [lines]="3" label="Chargement de la sauvegarde…" />
      } @else if (summary.backup().failed) {
        <ea-error message="La sauvegarde n’a pas pu être chargée." (retry)="summary.reload()" />
      } @else {
        <ea-stat label="Sauvegarde" [value]="vault() ? size(vault()!.storedBytes) : 'Non activée'">
          @if (vault(); as v) {
            <p class="stat__line">sur {{ size(v.quotaBytes) }} de quota</p>
            @if (v.lastCommitAt) {
              <p class="stat__line">
                Dernière synchronisation <ea-date [value]="v.lastCommitAt" />
              </p>
            }
          } @else {
            <p class="stat__line">Elle s’active dans Obsidian.</p>
          }
        </ea-stat>
      }

      <!-- Appareils -->
      @if (devices() === null) {
        <ea-skeleton [lines]="3" label="Chargement des appareils…" />
      } @else if (devicesFailed()) {
        <ea-error message="Les appareils n’ont pas pu être chargés." (retry)="loadDevices()" />
      } @else {
        <ea-stat label="Appareils reliés" [value]="'' + devices()!.length">
          @if (devices()![0]; as d) {
            <p class="stat__line">
              {{ d.name }}
              @if (d.lastUsedAt) {
                · <ea-date [value]="d.lastUsedAt" />
              }
            </p>
          }
          <p class="stat__line"><a [routerLink]="ROUTES.compteAppareils">Gérer</a></p>
        </ea-stat>
      }
    </div>

    <h2 class="section-title">Derniers documents</h2>
    @if (!summary.loaded()) {
      <ea-skeleton [lines]="3" />
    } @else if (summary.invoices().failed) {
      <ea-error message="Les factures n’ont pas pu être chargées." (retry)="summary.reload()" />
    } @else if (latest().length) {
      <ul class="docs" role="list">
        @for (i of latest(); track i.id) {
          <li>
            <span class="docs__name">{{ i.number }}</span>
            <span class="docs__meta">
              <ea-date [value]="i.issuedAt ?? ''" mode="short" /> ·
              <ea-money [value]="i.totalTtcCents ?? 0" tax="TTC" />
            </span>
            <a class="btn btn--ghost btn--sm" [href]="pdf(i.id ?? '')" download>
              <ea-icon name="download" [size]="14" /> PDF
            </a>
          </li>
        }
      </ul>
    } @else {
      <p class="field__hint">Aucune facture pour l’instant.</p>
    }

    <h2 class="section-title">Raccourcis</h2>
    <p class="secret-once__actions">
      <a
        class="btn btn--secondary btn--sm"
        [routerLink]="ROUTES.compteAssistantIa"
        fragment="copilot"
      >
        <ea-icon name="spark" [size]="14" /> Configurer l’assistant dans Obsidian
      </a>
      <a class="btn btn--secondary btn--sm" [routerLink]="ROUTES.compteFactures">
        <ea-icon name="download" [size]="14" /> Télécharger mes factures de l’année
      </a>
    </p>
  `,
})
export default class CompteVuePage implements OnInit {
  protected readonly ROUTES = ROUTES;
  protected readonly summary = inject(AccountSummary);
  private readonly account = inject(AccountApi);

  protected readonly devices = signal<Device[] | null>(null);
  protected readonly devicesFailed = signal(false);
  protected readonly size = bytes;
  protected readonly pdf = invoicePdfUrl;

  protected readonly vault = computed(() => this.summary.backup().value?.vault ?? null);
  protected readonly latest = computed(() => (this.summary.invoices().value ?? []).slice(0, 3));
  protected readonly creditsText = computed(() => creditsSentence(this.summary.credits()));
  protected readonly aiIncluded = computed(
    () => this.summary.usage().value?.periods?.[0]?.allowance_micro_eur ?? 0,
  );
  protected readonly aiUsed = computed(() => {
    const p = this.summary.usage().value?.periods?.[0];
    return (p?.spent_micro_eur ?? 0) as number;
  });

  constructor() {
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    // En arrivant dans le compte (pas en cliquant l'onglet depuis une autre rubrique) : l'onglet de l'étape où
    // en est le client (landing.ts), une fois le résumé du compte chargé.
    const router = inject(Router);
    const auth = inject(AuthService);
    const nav = router.currentNavigation() ?? router.lastSuccessfulNavigation();
    const from = nav?.previousNavigation?.finalUrl?.toString();
    if (withinAccount(from)) return;
    let done = false;
    effect(() => {
      const account = auth.account();
      if (done || !account || !this.summary.loaded()) return;
      done = true;
      const tab = landingTab(!!account.billing, !!this.summary.subscription());
      if (tab !== ROUTES.compte) void router.navigateByUrl(tab, { replaceUrl: true });
    });
  }

  ngOnInit(): void {
    this.loadDevices();
  }

  protected loadDevices(): void {
    this.devicesFailed.set(false);
    this.devices.set(null);
    this.account.devices().subscribe({
      next: (list) => this.devices.set(liveDevices(list)),
      error: () => {
        this.devicesFailed.set(true);
        this.devices.set([]);
      },
    });
  }

  /** Un lien d'action peut porter une ancre (`/compte/assistant-ia#credits`). */
  protected path(link: string): string {
    return link.split('#')[0];
  }

  protected fragment(link: string): string | undefined {
    return link.split('#')[1];
  }
}
