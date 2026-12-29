import { ChangeDetectionStrategy, Component } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { LINKS } from '../content/site';
import { pageMeta } from '../content/page-meta';
import { ROUTES } from '../routes';
import licenseText from '../../content/licence-gplv3.txt?raw';

const TITLE = 'Licence GPLv3 du code source · alex-app.fr';
const DESCRIPTION =
  'Le code source d’alex-app.fr est un logiciel libre publié sous GNU GPL v3 (GPL-3.0-only). Texte officiel intégral de la licence et lien vers le dépôt du plugin.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.licence),
};

/**
 * Licence du code source. Le texte est la version officielle verbatim de gnu.org
 * (src/content/licence-gplv3.txt) ; public/licence/LICENSE.md en est la copie téléchargeable.
 * Les deux fichiers doivent rester identiques, caractère pour caractère.
 */
@Component({
  selector: 'ea-licence',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [PageHero, EaIcon],
  template: `
    <ea-page-hero eyebrow="Code source">
      <span heading>Licence <em>GPLv3</em></span>
      <span lede
        >Le plugin alex-app.fr est un logiciel libre : vous pouvez l’utiliser, l’étudier, le
        modifier et le redistribuer. Le texte officiel ci-dessous fait foi.</span
      >
    </ea-page-hero>

    <div class="wrap legal">
      <section>
        <h2>GPL-3.0-only</h2>
        <p>
          Le dépôt du plugin est publié sous licence GNU General Public License v3, sans clause
          « or later » (GPL-3.0-only), avec son fichier
          <a [href]="links.code + '/blob/HEAD/LICENSE'" rel="noopener">LICENSE</a>. La marque
          alex-app.fr et les contenus rédactionnels de ce site ne sont pas couverts par cette
          licence.
        </p>
        <p class="cluster">
          <a class="btn btn--secondary" [href]="links.code" rel="noopener">
            Code source <ea-icon name="external" [size]="13" />
          </a>
          <a class="btn btn--secondary" href="/licence/LICENSE.md" download>
            Télécharger LICENSE.md
          </a>
          <a class="btn btn--secondary" href="https://www.gnu.org/licenses/gpl-3.0.html" rel="noopener">
            Texte officiel sur gnu.org <ea-icon name="external" [size]="13" />
          </a>
        </p>
      </section>

      <section>
        <h2>Texte intégral — anglais, version officielle</h2>
        <pre class="licence__text" tabindex="0" aria-label="Texte de la licence GPLv3">{{ licenseText }}</pre>
      </section>
    </div>
  `,
})
export default class LicencePage {
  protected readonly links = LINKS;
  protected readonly licenseText = licenseText;
}
