import { Injectable, PLATFORM_ID, computed, inject, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Observable, catchError, forkJoin, map, of } from 'rxjs';

import { AccountApi } from '../api/account.api';
import { BillingApi } from '../api/billing.api';
import { BackupApi } from '../api/backup.api';
import { LlmApi } from '../api/llm.api';
import type {
  BillingInvoice,
  BillingSubscription,
  Device,
  Entitlement,
  LlmUsageHistory,
  LlmWallet,
} from '../api/types';
import type { AccountBackup } from '../auth/api';
import { liveDevices } from '../auth/backup';
import { AuthService } from '../auth/auth.service';
import {
  accountActions,
  creditsState,
  currentSubscription,
  newDocuments,
  offerChip,
  tabBadges,
} from './account-summary.logic';

const INVOICES_SEEN = 'alex-factures-vues';

/** Une source du résumé : sa valeur, ou l'échec de son chargement (indépendant des autres). */
export interface Slot<T> {
  value: T | null;
  failed: boolean;
}

const empty = <T>(): Slot<T> => ({ value: null, failed: false });

/** Charge une source sans jamais faire échouer les autres (§S6 : une tuile en erreur n'empêche pas le reste). */
function slot<T>(source: Observable<T>): Observable<Slot<T>> {
  return source.pipe(
    map((value) => ({ value, failed: false })),
    catchError(() => of({ value: null, failed: true })),
  );
}

/**
 * L'état partagé de l'espace client (SPEC-00-socle.md §3.3) : abonnements, droits, sauvegarde, factures et, avec
 * l'offre IA, consommation et portefeuille. Chargé une fois par session, en parallèle ; **à invalider après toute
 * action d'abonnement ou d'achat** (`reload()`). Les dérivés (offre, badges, actions) viennent de
 * account-summary.logic.ts.
 */
@Injectable({ providedIn: 'root' })
export class AccountSummary {
  private readonly billing = inject(BillingApi);
  private readonly llm = inject(LlmApi);
  private readonly backupApi = inject(BackupApi);
  private readonly accountApi = inject(AccountApi);
  private readonly auth = inject(AuthService);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly loaded = signal(false);
  readonly subscriptions = signal<Slot<BillingSubscription[]>>(empty());
  readonly entitlements = signal<Slot<Entitlement[]>>(empty());
  readonly backup = signal<Slot<AccountBackup>>(empty());
  readonly invoices = signal<Slot<BillingInvoice[]>>(empty());
  readonly usage = signal<Slot<LlmUsageHistory>>(empty());
  readonly wallet = signal<Slot<LlmWallet>>(empty());
  readonly devices = signal<Slot<Device[]>>(empty());
  private readonly invoicesSeen = signal<string | null>(this.readSeen());
  private loading: string | null = null;

  /** Le compte a l'offre IA (rôle géré LLM_ROUTER). */
  readonly hasAi = computed(() => this.auth.account()?.roles.includes('LLM_ROUTER') ?? false);
  readonly subscription = computed(() => currentSubscription(this.subscriptions().value));
  readonly chip = computed(() => offerChip(this.subscription()));
  /** Aucun appareil relié (liste chargée) : le compte invite à installer alex-app.fr. */
  readonly noDevice = computed(() => {
    const list = this.devices().value;
    return list !== null && liveDevices(list).length === 0;
  });
  readonly credits = computed(() => creditsState(this.usage().value, this.wallet().value));
  readonly actions = computed(() =>
    accountActions({
      account: this.auth.account(),
      subscription: this.subscription(),
      backup: this.backup().value,
      credits: this.credits(),
    }),
  );
  readonly badges = computed(() =>
    tabBadges({
      account: this.auth.account(),
      subscription: this.subscription(),
      backup: this.backup().value,
      credits: this.credits(),
      newInvoices: newDocuments(this.invoices().value, this.invoicesSeen()),
      now: Date.now(),
    }),
  );

  /** Charge le résumé une fois pour l'utilisateur connecté (rien au pré-rendu). */
  ensureLoaded(): void {
    const id = this.auth.account()?.id ?? null;
    if (!this.browser || !id || this.loading === id) return;
    this.loading = id;
    this.reload();
  }

  /** Recharge tout (après une souscription, un changement d'offre, un achat). */
  reload(): void {
    const ai = this.hasAi();
    forkJoin({
      subscriptions: slot(this.billing.subscriptions()),
      entitlements: slot(this.billing.entitlements()),
      backup: slot(this.backupApi.get()),
      invoices: slot(this.billing.invoices()),
      usage: ai ? slot(this.llm.usage()) : of(empty<LlmUsageHistory>()),
      wallet: ai ? slot(this.llm.wallet()) : of(empty<LlmWallet>()),
      devices: slot(this.accountApi.devices()),
    }).subscribe((r) => {
      this.subscriptions.set(r.subscriptions);
      this.entitlements.set(r.entitlements);
      this.backup.set(r.backup);
      this.invoices.set(r.invoices);
      this.usage.set(r.usage);
      this.wallet.set(r.wallet);
      this.devices.set(r.devices);
      this.loaded.set(true);
    });
  }

  /** L'onglet Factures a été vu : les documents actuels ne sont plus « nouveaux ». */
  markInvoicesSeen(): void {
    const latest = (this.invoices().value ?? [])
      .map((i) => i.issuedAt ?? '')
      .sort()
      .at(-1);
    const seen = latest ?? new Date().toISOString();
    this.invoicesSeen.set(seen);
    try {
      localStorage.setItem(INVOICES_SEEN, seen);
    } catch {
      /* stockage indisponible : le badge reviendra à la prochaine visite */
    }
  }

  private readSeen(): string | null {
    try {
      // Jamais vu : rien n'est « nouveau » tant que l'onglet n'a pas été ouvert une première fois.
      return typeof localStorage === 'undefined' ? null : localStorage.getItem(INVOICES_SEEN);
    } catch {
      return null;
    }
  }
}
