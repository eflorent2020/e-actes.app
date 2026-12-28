import { Injectable, inject } from '@angular/core';
import type { Observable } from 'rxjs';

import { ApiClient } from './http';
import type {
  AccountProduct,
  BillingInvoice,
  BillingOrder,
  BillingSubscription,
  CheckoutResponse,
  Entitlement,
  PublicProduct,
  SubscriptionChange,
} from './types';

/** Chemin du PDF d'une facture, pour un lien direct (cookie de session, nom de fichier par le serveur). */
export function invoicePdfUrl(id: string): string {
  return `/api/account/billing/invoices/${encodeURIComponent(id)}.pdf`;
}

/**
 * La facturation du compte (tag Billing, CONCEPTION-facturation.md) : rien n'est accordé au retour du navigateur,
 * seulement à l'événement vérifié du prestataire — l'interface attend l'état du serveur (polling).
 */
/** `GET /billing/status`, `GET /account/billing/status`. */
export interface BillingStatus {
  paymentsOpen: boolean;
  testMode: boolean;
}

@Injectable({ providedIn: 'root' })
export class BillingApi {
  private readonly api = inject(ApiClient);

  /** Le catalogue public (page de vente, sans session). */
  catalog(): Observable<PublicProduct[]> {
    return this.api.get<PublicProduct[]>('/billing/catalog');
  }

  /** Les paiements sont-ils ouverts ? (page de vente, sans session ; faux : 503 BILLING_DISABLED au paiement) */
  status(): Observable<BillingStatus> {
    return this.api.get<BillingStatus>('/billing/status');
  }

  /**
   * La même chose pour ce compte : un testeur de la facturation (ADMIN, BILLING_TESTER) paie sur le canal de test
   * (`testMode` : cartes de test, factures TEST-F…, e-mails « [TEST] »).
   */
  accountStatus(): Observable<BillingStatus> {
    return this.api.get<BillingStatus>('/account/billing/status');
  }

  /** Les produits, avec l'éligibilité du compte et la raison d'un refus. */
  products(): Observable<AccountProduct[]> {
    return this.api.get<AccountProduct[]>('/account/billing/products');
  }

  /** Commande (recharge) ou souscription : l'URL de la page du prestataire. */
  /** `termsVersion` : la version des conditions générales que l'acheteur a acceptée. */
  checkout(priceId: string, trial: boolean, termsVersion: string): Observable<CheckoutResponse> {
    return this.api.post<CheckoutResponse>('/account/billing/checkout', {
      priceId,
      trial,
      termsVersion,
    });
  }

  orders(): Observable<BillingOrder[]> {
    return this.api.get<BillingOrder[]>('/account/billing/orders');
  }

  order(id: string): Observable<BillingOrder> {
    return this.api.get<BillingOrder>(`/account/billing/orders/${encodeURIComponent(id)}`);
  }

  subscriptions(): Observable<BillingSubscription[]> {
    return this.api.get<BillingSubscription[]>('/account/billing/subscriptions');
  }

  /** Montée immédiate (prorata) ou descente à la fin de la période. */
  changeLevel(subscriptionId: string, priceId: string): Observable<SubscriptionChange> {
    return this.api.post<SubscriptionChange>(
      `/account/billing/subscriptions/${encodeURIComponent(subscriptionId)}/change`,
      { priceId },
    );
  }

  cancelPendingChange(subscriptionId: string): Observable<void> {
    return this.api.delete<void>(
      `/account/billing/subscriptions/${encodeURIComponent(subscriptionId)}/pending-change`,
    );
  }

  /** Le portail du prestataire (carte, résiliation) : une URL à ouvrir dans un nouvel onglet. */
  portal(): Observable<{ url?: string }> {
    return this.api.post<{ url?: string }>('/account/billing/portal');
  }

  invoices(): Observable<BillingInvoice[]> {
    return this.api.get<BillingInvoice[]>('/account/billing/invoices');
  }

  entitlements(): Observable<Entitlement[]> {
    return this.api.get<Entitlement[]>('/account/billing/entitlements');
  }
}
