import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import type { PublicProduct } from '../api/types';
import { EaMoney } from './data/display';
import { EaIcon } from './icon';

/**
 * La carte d'une offre (/tarifs, /compte/abonnement) : nom, prix HT en grand et TTC dessous, ce qu'elle comprend
 * (`features` du catalogue, en base ; à défaut sa description), puis les actions de la page (contenu projeté).
 * L'offre de niveau 2 (avec IA) est mise en avant.
 */
@Component({
  selector: 'ea-offer-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaMoney, EaIcon],
  template: `
    <article class="offer" [class.offer--featured]="featured()">
      @if (featured()) {
        <p class="badge badge--info">Recommandée</p>
      }
      @if (level() === 2) {
        <h2>{{ product().displayName }}</h2>
      } @else {
        <h3>{{ product().displayName }}</h3>
      }
      @if (price(); as pr) {
        <p class="offer__price">
          <strong><ea-money [value]="pr.amountHtCents ?? 0" tax="HT" /></strong>
          <span>{{ pr.billingInterval === 'YEAR' ? 'par an' : 'par mois' }}</span>
        </p>
        <p class="field__hint">
          <ea-money [value]="pr.amountTtcCents ?? 0" tax="TTC" />
          {{ pr.billingInterval === 'YEAR' ? 'par an' : 'par mois' }}
        </p>
      }
      @if (product().features?.length) {
        <ul class="offer__features" role="list">
          @for (f of product().features; track f) {
            <li><ea-icon name="check" [size]="14" /> {{ f }}</li>
          }
        </ul>
      } @else if (product().description) {
        <p class="field__hint">{{ product().description }}</p>
      }
      <ng-content />
    </article>
  `,
})
export class EaOfferCard {
  readonly product = input.required<PublicProduct>();
  /** Le niveau du titre dans la page (2 sur /tarifs, 3 sous une section de l'espace client). */
  readonly level = input<2 | 3>(3);
  protected readonly featured = computed(() => this.product().tier === 2);
  protected readonly price = computed(() => {
    const prices = this.product().prices ?? [];
    return prices.find((x) => x.billingInterval === 'MONTH') ?? prices[0] ?? null;
  });
}
