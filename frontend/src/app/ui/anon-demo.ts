import { ChangeDetectionStrategy, Component, signal } from '@angular/core';

import { autoLoop } from './auto-loop';
import { EaLoopToggle } from './loop-toggle';
import { EaIcon } from './icon';

/** Un morceau de la note : texte courant, nom de personne (remplacé) ou donnée conservée (lisible). */
type Segment = { text: string } | { real: string; token: string } | { kept: string };

/**
 * Démonstration de l’anonymisation, sur un extrait fictif de conclusions JAF. Les remplacements suivent
 * la règle du plugin : seuls les noms de personnes deviennent des jetons stables (initiales + rang),
 * les dates, montants et juridictions restent lisibles.
 *
 * La boucle lente (rythme, fondus, pauses, reprise après clic, reduced-motion) est partagée avec les
 * autres démos via `autoLoop` — voir ui/auto-loop.ts.
 */
const NOTE: Segment[] = [
  { text: 'Par jugement du ' },
  { kept: '12 mars 2025' },
  { text: ', le juge aux affaires familiales du ' },
  { kept: 'tribunal judiciaire de Lyon' },
  { text: ' a fixé la résidence de l’enfant chez Mme ' },
  { real: 'Claire MARTIN', token: 'CMA_1' },
  { text: '. M. ' },
  { real: 'Jean DUPONT', token: 'JDU_1' },
  { text: ' verse une contribution de ' },
  { kept: '350 €' },
  { text: ' par mois. Depuis septembre, ' },
  { real: 'Jean DUPONT', token: 'JDU_1' },
  { text: ' n’exerce plus son droit de visite ; Mme ' },
  { real: 'Claire MARTIN', token: 'CMA_1' },
  { text: ' sollicite la révision de la pension (RG ' },
  { kept: '25/04812' },
  { text: ').' },
];

@Component({
  selector: 'ea-anon-demo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon, EaLoopToggle],
  template: `
    <figure
      class="console"
      aria-label="Démonstration : une note avant et après anonymisation"
      (focusin)="loop.onFocusIn()"
      (focusout)="loop.focused.set(false)"
    >
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">
          {{
            anonymised()
              ? 'Bac à sable/2026-014/Conclusions.md'
              : '2026-014 Martin c. Dupont/Conclusions.md'
          }}
        </span>
        <span class="demo__controls">
          <span
            class="anon__switch"
            role="group"
            aria-label="Version affichée — alternance automatique ; cliquez pour choisir, la boucle reprend après 25 secondes"
          >
            <button type="button" [attr.aria-pressed]="!anonymised()" (click)="loop.choose(false)">
              Original
            </button>
            <button type="button" [attr.aria-pressed]="anonymised()" (click)="loop.choose(true)">
              Copie anonymisée
            </button>
          </span>
          <ea-loop-toggle [loop]="loop" />
        </span>
      </div>

      <!-- Texte courant dans un ng-container : Angular retire alors les blancs du gabarit, pas d’espace avant la ponctuation. -->
      <!-- aria-live coupé pendant la boucle : un lecteur d’écran ne doit pas être interrompu toutes les 7 s. -->
      <p
        class="anon__text"
        [class.is-fading]="loop.fading()"
        [attr.aria-live]="loop.looping() ? 'off' : 'polite'"
      >
        @for (seg of note; track $index) {
          @if ('real' in seg) {
            <mark [class.is-real]="!anonymised()" [class.is-token]="anonymised()">{{
              anonymised() ? seg.token : seg.real
            }}</mark>
          } @else if ('kept' in seg) {
            <span class="kept">{{ seg.kept }}</span>
          } @else {
            <ng-container>{{ seg.text }}</ng-container>
          }
        }
      </p>

      <div class="anon__legend">
        <span><i style="background: var(--real)"></i>Nom de personne</span>
        <span
          ><i style="background: var(--token)"></i>Jeton stable, identique dans tout le
          dossier</span
        >
        <span
          ><i style="background: var(--ok)"></i>Reste lisible : dates, montants, juridiction, n°
          RG</span
        >
      </div>
      <!-- Toujours dans le flux (opacity/visibility) : la légende ne décale jamais la mise en page. -->
      <figcaption class="anon__dict" [class.is-off]="!anonymised()" [attr.aria-hidden]="!anonymised()">
        <ea-icon name="lock" [size]="14" />
        <span
          >Dictionnaire de ré-identification chiffré par mot de passe, rangé avec la copie.</span
        >
      </figcaption>
    </figure>
  `,
})
export class AnonDemo {
  protected readonly note = NOTE;
  protected readonly anonymised = signal(true);
  protected readonly loop = autoLoop(this.anonymised);
}