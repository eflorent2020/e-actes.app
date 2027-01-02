import { ChangeDetectionStrategy, Component } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import { PageHero } from '../ui/page-hero';
import { EDITOR, HOST, LINKS } from '../content/site';
import { pageMeta } from '../content/page-meta';
import { ROUTES } from '../routes';

const TITLE = 'Mentions légales · alex-app.fr';
const DESCRIPTION = 'Éditeur, hébergeur et licence du site www.alex-app.fr.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.mentionsLegales),
};

@Component({
  selector: 'ea-mentions-legales',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [PageHero],
  template: `
    <ea-page-hero eyebrow="Informations légales">
      <span heading>Mentions légales</span>
      <span lede
        >Article 6 III de la loi n° 2004-575 du 21 juin 2004 pour la confiance dans l’économie
        numérique.</span
      >
    </ea-page-hero>

    <div class="wrap legal">
      <section>
        <h2>Éditeur</h2>
        <dl class="kv">
          <dt>Éditeur</dt>
          <dd>
            <strong>{{ editor.name }}, {{ editor.status }}</strong
            >, {{ editor.profession }}
          </dd>
          <dt>Nom commercial</dt>
          <dd>{{ editor.tradeName }}</dd>
          <dt>Adresse</dt>
          <dd>{{ editor.address }}</dd>
          <dt>SIREN</dt>
          <dd>{{ editor.siren }}</dd>
          <dt>SIRET</dt>
          <dd>{{ editor.siret }}</dd>
          <dt>TVA</dt>
          <dd>{{ editor.vat }}</dd>
          <dt>Ordre professionnel</dt>
          <dd>{{ editor.bar }}</dd>
          <dt>Directeur de la publication</dt>
          <dd>{{ editor.director }}</dd>
          <dt>Contact</dt>
          <dd>
            <a [href]="'mailto:' + editor.email">{{ editor.email }}</a> ·
            <a [href]="editor.phoneHref">{{ editor.phone }}</a>
          </dd>
        </dl>
      </section>

      <section>
        <h2>Hébergeur</h2>
        <p>
          {{ host.name }}, {{ host.form }} au capital de {{ host.capital }}, {{ host.address }}.
        </p>
      </section>

      <section>
        <h2>Logiciel</h2>
        <p>
          L’application alex-app.fr est distribuée sous licence GNU Affero GPL version 3. Son code source
          est public :
          <a [href]="links.code" rel="noopener">{{ links.code }}</a>. Les composants tiers embarqués
          conservent leur propre licence (liste dans le fichier THIRD-PARTY-NOTICES.md de chaque
          version).
        </p>
        <p>
          Obsidian est une marque de Dynalist Inc. Légifrance est un service de la DILA, Judilibre
          un service de la Cour de cassation. alex-app.fr n’est affilié à aucun d’eux.
        </p>
      </section>
    </div>
  `,
})
export default class MentionsLegalesPage {
  protected readonly editor = EDITOR;
  protected readonly host = HOST;
  protected readonly links = LINKS;
}
