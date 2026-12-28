import { ChangeDetectionStrategy, Component } from '@angular/core';

import { EaAlert } from './alert';

/**
 * Bandeau des testeurs de la facturation (MODOP-Stripe.md) : ce compte paie sur le canal de test de Stripe.
 * Affiché par /offres, /compte/abonnement et le parcours d'achat quand `GET /account/billing/status` dit `testMode`.
 */
@Component({
  selector: 'ea-test-payments',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert],
  template: `
    <ea-alert kind="info">
      <strong>Paiements de test.</strong> Votre compte est testeur : seules les cartes de test de
      Stripe fonctionnent (<code>4242 4242 4242 4242</code>, date future, code quelconque). Aucun
      argent ne circule ; les factures portent le numéro <code>TEST-…</code> et n’ont aucune valeur.
    </ea-alert>
  `,
})
export class EaTestPayments {}
