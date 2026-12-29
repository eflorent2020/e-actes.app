import { ChangeDetectionStrategy, Component } from '@angular/core';

import { EaAlert } from './alert';

/**
 * Bandeau des testeurs de la facturation (MODOP-Stripe.md) : ce compte paie sur le canal de test de Stripe.
 * Affiché par /tarifs et, sous le choix de l'offre ou le parcours d'achat, par /compte/abonnement, quand `GET /account/billing/status` dit `testMode`.
 */
@Component({
  selector: 'ea-test-payments',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert],
  template: `
    <ea-alert kind="info">
      <p>
        <strong>Paiements de test.</strong> Votre compte est testeur : aucun argent ne circule, et
        les factures, numérotées <code>TEST-…</code>, n’ont aucune valeur.
      </p>
      <p>
        Seules les cartes de test de Stripe fonctionnent : <code>4242 4242 4242 4242</code>, une
        date future et un code quelconque.
      </p>
    </ea-alert>
  `,
})
export class EaTestPayments {}
