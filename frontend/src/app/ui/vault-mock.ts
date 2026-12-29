import { ChangeDetectionStrategy, Component } from '@angular/core';

import { EaIcon } from './icon';

/** Maquette du coffre Obsidian : l’arborescence du cabinet et une note de délai typée. Données fictives. */
@Component({
  selector: 'ea-vault-mock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <figure
      class="console"
      aria-label="Aperçu d’un coffre Obsidian géré par alex-app.fr (données fictives)"
    >
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">Cabinet · Obsidian</span>
      </div>
      <div class="vault">
        <nav class="vault__tree" aria-hidden="true">
          <ul>
            <li>
              <span><ea-icon name="inbox" [size]="13" />A classer</span>
            </li>
            <li>
              <span class="is-open"><ea-icon name="folder" [size]="13" />Dossiers</span>
              <ul>
                <li>
                  <span class="is-open"
                    ><ea-icon name="folder" [size]="13" />2026-014 Martin c. Dupont</span
                  >
                  <ul>
                    <li>
                      <span><ea-icon name="folder" [size]="13" />JAF fond 25/04812</span>
                    </li>
                    <li>
                      <span><ea-icon name="folder" [size]="13" />Pièces</span>
                    </li>
                    <li>
                      <span class="is-active"
                        ><ea-icon name="clock" [size]="13" />Délai conclusions</span
                      >
                    </li>
                    <li>
                      <span><ea-icon name="mail" [size]="13" />Correspondance</span>
                    </li>
                  </ul>
                </li>
              </ul>
            </li>
            <li>
              <span class="is-sandbox"><ea-icon name="mask" [size]="13" />Bac à sable</span>
            </li>
            <li>
              <span><ea-icon name="book" [size]="13" />Documentation</span>
            </li>
            <li>
              <span><ea-icon name="layers" [size]="13" />Archives</span>
            </li>
          </ul>
        </nav>

        <div class="vault__note">
          <div class="cluster" style="gap: 0.5rem">
            <span class="chip chip--sm chip--accent">à vérifier</span>
            <span class="chip chip--sm chip--dark">délai</span>
          </div>
          <p class="vault__title">Délai : conclusions en réponse</p>
          <dl class="props">
            <dt>dossier</dt>
            <dd>[[2026-014 Martin c. Dupont]]</dd>
            <dt>procedure</dt>
            <dd>[[JAF fond 25/04812]]</dd>
            <dt>point_depart</dt>
            <dd>2026-11-19</dd>
            <dt>echeance</dt>
            <dd class="is-warn">2026-12-21 (19, un samedi)</dd>
            <dt>base_legale</dt>
            <dd>CPC art. 641, 642</dd>
            <dt>rappels</dt>
            <dd>J-1, J</dd>
          </dl>
          <p class="vault__body">
            Échéance reportée au <strong>premier jour ouvrable</strong> (art. 642 CPC). Date
            calculée, marquée <strong>à vérifier</strong> tant qu’un avocat ne l’a pas confirmée.
            Elle part automatiquement dans votre calendrier habituel et le calendrier Outlook du
            cabinet.
          </p>
        </div>
      </div>
    </figure>
  `,
})
export class VaultMock {}
