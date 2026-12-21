import { ChangeDetectionStrategy, Component } from '@angular/core';

import { EaIcon } from './icon';

/**
 * Aperçu d'un export Word avec le modèle de présentation du cabinet : en-tête complet en première page,
 * allégé ensuite, pied de page « Page X sur Y ». Dessin purement décoratif, cabinet fictif.
 */
@Component({
  selector: 'ea-doc-mock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <figure
      class="docmock"
      aria-label="Aperçu d’un acte exporté en Word avec le papier à en-tête du cabinet"
    >
      <div class="docmock__stage" aria-hidden="true">
        <div class="docmock__sheet docmock__sheet--back">
          <div class="docmock__head docmock__head--light">
            <b>Cabinet Exemple</b><span>Assignation en divorce</span>
          </div>
          <div class="docmock__lines">
            <i></i><i></i><i class="s"></i><i></i><i></i><i class="m"></i>
          </div>
          <div class="docmock__foot">Page 2 sur 4</div>
        </div>

        <div class="docmock__sheet">
          <div class="docmock__head">
            <div class="docmock__brand">
              <span class="docmock__logo"></span>
              <span><b>CABINET EXEMPLE</b><small>Avocat au barreau de Lyon</small></span>
            </div>
            <small class="docmock__addr">1 place Bellecour<br />69002 Lyon<br />Toque 000</small>
          </div>
          <p class="docmock__title">ASSIGNATION EN DIVORCE</p>
          <p class="docmock__h1">À LA REQUÊTE DE :</p>
          <div class="docmock__lines"><i></i><i></i><i class="m"></i></div>
          <p class="docmock__h1">CONTRE :</p>
          <div class="docmock__lines"><i></i><i class="s"></i></div>
          <p class="docmock__h1">PLAISE AU JUGE AUX AFFAIRES FAMILIALES :</p>
          <div class="docmock__lines">
            <i></i><i></i><i class="m"></i><i></i><i></i><i class="s"></i>
          </div>
          <div class="docmock__foot">Cabinet Exemple · Page 1 sur 4</div>
        </div>
      </div>
      <figcaption class="anon__dict">
        <ea-icon name="layers" [size]="14" />
        <span>Standard.docx · 60 Documentation/Modèles/Présentations/</span>
      </figcaption>
    </figure>
  `,
})
export class DocMock {}
