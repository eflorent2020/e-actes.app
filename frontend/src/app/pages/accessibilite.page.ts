import { AsyncPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { injectContent } from '@analogjs/content';
import type { RouteMeta } from '@analogjs/router';

import { PageHero } from '../ui/page-hero';
import { pageMeta } from '../content/page-meta';
import { ROUTES } from '../routes';

const TITLE = 'Accessibilité · alex-app.fr';
const DESCRIPTION =
  'Accessibilité d’alex-app.fr : la démarche WCAG 2.2 AA, ce qui est vérifié, les limites connues et comment signaler un problème.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.accessibilite),
};

/** La déclaration d'accessibilité : src/content/accessibilite.md, rendu au pré-rendu. */
@Component({
  selector: 'ea-accessibilite',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [AsyncPipe, PageHero],
  template: `
    <ea-page-hero eyebrow="Informations légales">
      <span heading>Accessibilité</span>
      <span lede
        >Une démarche volontaire, au niveau AA des WCAG 2.2 : ce qui est vérifié, ce qui ne l’est
        pas encore, et comment nous signaler un problème.</span
      >
    </ea-page-hero>

    <div class="wrap wrap--narrow article">
      @if (file$ | async; as file) {
        <div class="prose" [innerHTML]="html(file.content)"></div>
      }
    </div>
  `,
})
export default class AccessibilitePage {
  protected readonly file$ = injectContent({ customFilename: 'accessibilite' });

  protected html(content: unknown): string {
    return typeof content === 'string' ? content : '';
  }
}
