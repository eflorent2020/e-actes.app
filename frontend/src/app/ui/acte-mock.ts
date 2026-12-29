import { ChangeDetectionStrategy, Component, signal } from '@angular/core';

import { autoLoop } from './auto-loop';
import { EaLoopToggle } from './loop-toggle';
import { EaIcon } from './icon';

/** Texte du modèle, ou variable `{{…}}` avec sa valeur tirée des fiches (absente : reste en place). */
type Segment = { text: string } | { name: string; value?: string };

/**
 * Démonstration du modèle d'acte : les variables du guide utilisateur du plugin, remplies depuis les
 * fiches client et partie adverse du dossier. Données fictives ; une valeur manque exprès, pour montrer
 * qu'elle reste `{{…}}` avec une notice.
 */
const MODELE: Segment[] = [
  { text: 'À LA REQUÊTE DE :\n' },
  { name: 'civilite', value: 'Madame' },
  { text: ' ' },
  { name: 'prenom', value: 'Claire' },
  { text: ' ' },
  { name: 'nom', value: 'MARTIN' },
  { text: ', ' },
  { name: 'ne_le', value: 'née le' },
  { text: ' ' },
  { name: 'date_naissance', value: '1er mars 1985' },
  { text: ' à ' },
  { name: 'naissance_ville', value: 'Villeurbanne' },
  { text: ' (' },
  { name: 'naissance_region', value: 'RHÔNE' },
  { text: '), de nationalité ' },
  { name: 'nationalite', value: 'française' },
  { text: ', ' },
  { name: 'profession', value: 'infirmière' },
  { text: ', demeurant ' },
  { name: 'domicile_adresse_ligne1', value: '12 rue Paul Bert' },
  { text: ', ' },
  { name: 'domicile_code_postal', value: '69003' },
  { text: ' ' },
  { name: 'domicile_ville', value: 'Lyon' },
  { text: '.\n\nCONTRE :\n' },
  { name: 'adverse_civilite', value: 'Monsieur' },
  { text: ' ' },
  { name: 'adverse_prenom', value: 'Jean' },
  { text: ' ' },
  { name: 'adverse_nom', value: 'DUPONT' },
  { text: ', ' },
  { name: 'adverse_profession' },
  { text: ', ayant pour avocat Maître ' },
  { name: 'avocat_adverse', value: 'Paul DURAND' },
  { text: ', avocat au barreau de ' },
  { name: 'avocat_adverse_barreau', value: 'Lyon' },
  { text: '.' },
];

@Component({
  selector: 'ea-acte-mock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon, EaLoopToggle],
  template: `
    <figure
      class="console"
      aria-label="Démonstration : un modèle d’acte et l’acte généré (données fictives)"
      (focusin)="loop.onFocusIn()"
      (focusout)="loop.focused.set(false)"
    >
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">
          {{
            generated()
              ? '2026-014 Martin c. Dupont/Assignation/_Acte.md'
              : 'Documentation/Modèles/Actes/Assignation en divorce.md'
          }}
        </span>
        <span class="demo__controls">
          <span
            class="anon__switch"
            role="group"
            aria-label="Version affichée — alternance automatique ; cliquez pour choisir, la boucle reprend après 25 secondes"
          >
            <button type="button" [attr.aria-pressed]="!generated()" (click)="loop.choose(false)">
              Modèle
            </button>
            <button type="button" [attr.aria-pressed]="generated()" (click)="loop.choose(true)">
              Acte généré
            </button>
          </span>
          <ea-loop-toggle [loop]="loop" />
        </span>
      </div>

      <!-- Texte courant dans un ng-container : Angular retire alors les blancs du gabarit. -->
      <p
        class="acte__text"
        [class.is-fading]="loop.fading()"
        [attr.aria-live]="loop.looping() ? 'off' : 'polite'"
      >
        @for (seg of modele; track $index) {
          @if ('name' in seg) {
            @if (generated() && seg.value) {
              <mark class="is-value">{{ seg.value }}</mark>
            } @else {
              <mark class="is-var" [class.is-missing]="generated()">{{ brace(seg.name) }}</mark>
            }
          } @else {
            <ng-container>{{ seg.text }}</ng-container>
          }
        }
      </p>

      @if (generated()) {
        <figcaption class="anon__dict acte__notice">
          <ea-icon name="alert" [size]="14" />
          <span
            >Variable sans valeur : adverse_profession. Complétez la fiche de la partie
            adverse.</span
          >
        </figcaption>
      } @else {
        <figcaption class="anon__dict">
          <ea-icon name="users" [size]="14" />
          <span>Valeurs tirées des fiches client et partie adverse liées au dossier.</span>
        </figcaption>
      }
    </figure>
  `,
})
export class ActeMock {
  protected readonly modele = MODELE;
  protected readonly generated = signal(true);
  protected readonly loop = autoLoop(this.generated);
  protected brace(name: string): string {
    return `{{${name}}}`;
  }
}
