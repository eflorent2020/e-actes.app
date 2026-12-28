import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { EaIcon } from './icon';

/**
 * Les états communs d'un écran (SPEC-00-socle.md §6) : chargement à la forme du contenu, vide utile, erreur
 * avec « Réessayer », service désactivé. Chaque écran connecté les utilise plutôt qu'un texte improvisé.
 */

/** Chargement : des barres à la forme du contenu, jamais un spinner seul. Muet pour les lecteurs d'écran. */
@Component({
  selector: 'ea-skeleton',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="skeleton" role="status" [attr.aria-label]="label()">
      @for (w of widths(); track $index) {
        <span class="skeleton__line" [style.width.%]="w" aria-hidden="true"></span>
      }
    </div>
  `,
})
export class EaSkeleton {
  /** Nombre de lignes simulées. */
  readonly lines = input(3);
  readonly label = input('Chargement…');
  protected readonly widths = computed(() =>
    Array.from({ length: this.lines() }, (_, i) =>
      i === this.lines() - 1 ? 60 : 100 - (i % 3) * 8,
    ),
  );
}

/** Rien à montrer : un message utile et, en contenu projeté, l'action qui fait avancer. */
@Component({
  selector: 'ea-empty',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <div class="state state--empty">
      <ea-icon [name]="icon()" [size]="22" />
      <div class="state__body">
        <p class="state__title">{{ title() }}</p>
        <div class="state__text"><ng-content /></div>
      </div>
    </div>
  `,
})
export class EaEmpty {
  readonly title = input.required<string>();
  readonly icon = input('inbox');
}

/** Échec de chargement : le message (déjà traduit) et « Réessayer » ; le reste de la page reste utilisable. */
@Component({
  selector: 'ea-error',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <div class="state state--error" role="alert">
      <ea-icon name="alert" [size]="22" />
      <div class="state__body">
        <p class="state__title">{{ message() }}</p>
        <button type="button" class="btn btn--secondary btn--sm" (click)="retry.emit()">
          <ea-icon name="refresh" [size]="14" /> Réessayer
        </button>
      </div>
    </div>
  `,
})
export class EaError {
  readonly message = input.required<string>();
  readonly retry = output<void>();
}

/** Service désactivé (503 `BILLING_DISABLED`, `LLM_NOT_CONFIGURED`…) : un bandeau informatif, sans jargon. */
@Component({
  selector: 'ea-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <div class="state state--notice" role="status">
      <ea-icon name="info" [size]="18" />
      <div class="state__body"><ng-content /></div>
    </div>
  `,
})
export class EaNotice {}
