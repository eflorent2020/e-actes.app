import { AsyncPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { injectContent } from '@analogjs/content';
import type { RouteMeta } from '@analogjs/router';

import { PageHero } from '../ui/page-hero';
import { pageMeta } from '../content/page-meta';
import { ROUTES } from '../routes';

const TITLE = 'Conditions générales d’utilisation et de vente · alex-app.fr';
const DESCRIPTION =
  'Conditions générales d’utilisation et de vente d’alex-app.fr, réservées aux avocats : offres, prix, abonnement, renouvellement, résiliation, remboursement, support.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.conditionsGenerales),
};

/** Le texte vient de src/content/conditions-generales.md, rendu au pré-rendu ; une version datée par fichier. */
@Component({
  selector: 'ea-conditions-generales',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [AsyncPipe, PageHero],
  template: `
    <ea-page-hero eyebrow="Informations légales">
      <span heading>Conditions générales d’utilisation et de vente</span>
      <span lede
        >Réservées aux avocats. Version du 1er janvier 2027, en vigueur à compter de cette
        date.</span
      >
    </ea-page-hero>

    <div class="wrap wrap--narrow article">
      @if (file$ | async; as file) {
        <div class="prose" [innerHTML]="html(file.content)"></div>
      }
    </div>
  `,
})
export default class ConditionsGeneralesPage {
  protected readonly file$ = injectContent({ customFilename: 'conditions-generales' });

  protected html(content: unknown): string {
    return typeof content === 'string' ? content : '';
  }
}
