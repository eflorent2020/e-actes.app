import { ChangeDetectionStrategy, Component } from '@angular/core';

import { EaIcon } from './icon';

/**
 * « Paiement sécurisé » (/compte/abonnement, sous le choix de l'offre) : où se saisit la carte, qui la traite, les
 * moyens acceptés. Pas de logo de certification (le PCI SSC n'en autorise pas l'usage aux marchands) : la
 * certification de Stripe est citée en texte. Badge « Powered by Stripe » officiel (ressources de marque de Stripe :
 * autorisé sur les pages de paiement, lié à stripe.com), tel quel.
 */
@Component({
  selector: 'ea-secure-payment',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <section class="secure-pay" aria-labelledby="secure-pay-title">
      <div class="secure-pay__head">
        <h2 class="secure-pay__title" id="secure-pay-title">
          <ea-icon name="lock" [size]="16" /> Paiement sécurisé
        </h2>
        <a class="secure-pay__badge" href="https://stripe.com/fr" rel="noopener">
          <img
            src="/paiement/powered-by-stripe.svg"
            alt="Powered by Stripe"
            width="150"
            height="34"
            loading="lazy"
            decoding="async"
          />
        </a>
      </div>
      <p>
        Le paiement se fait sur la page sécurisée de
        <a href="https://stripe.com/fr" rel="noopener">Stripe</a>, prestataire certifié PCI DSS
        niveau 1 : vos coordonnées bancaires y sont saisies, alex-app.fr ne les voit jamais. Votre
        banque peut vous demander de confirmer le paiement (3-D Secure).
      </p>
      <ul class="secure-pay__means" aria-label="Moyens de paiement acceptés">
        <li><ea-icon name="check" [size]="14" /> Carte bancaire : CB, Visa, Mastercard</li>
        <li>
          <ea-icon name="clock" [size]="14" /> Prélèvement SEPA
          <span class="badge badge--info">bientôt</span>
        </li>
      </ul>
    </section>
  `,
})
export class EaSecurePayment {}
