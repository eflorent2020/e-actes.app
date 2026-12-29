import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import type { AutoLoop } from './auto-loop';
import { EaIcon } from './icon';

/**
 * Pause / Lecture d'une démo qui alterne seule (ui/auto-loop.ts) : ce qui bouge plus de 5 s se met en pause à la
 * demande (WCAG 2.2.2). Absent quand la boucle ne tourne pas (« réduire les animations »).
 */
@Component({
  selector: 'ea-loop-toggle',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    @if (loop().autoplay()) {
      <button
        type="button"
        class="loop-toggle"
        [attr.aria-label]="loop().paused() ? 'Relancer l’animation' : 'Mettre l’animation en pause'"
        [attr.title]="loop().paused() ? 'Lecture' : 'Pause'"
        (click)="loop().togglePause()"
      >
        <ea-icon [name]="loop().paused() ? 'play' : 'pause'" [size]="14" />
      </button>
    }
  `,
})
export class EaLoopToggle {
  readonly loop = input.required<AutoLoop>();
}
