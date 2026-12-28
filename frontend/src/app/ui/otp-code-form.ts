import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';

import type { OtpCodeRequest } from '../api/types';
import { recoveryCode, totpDigits } from '../auth/otp-code';
import { EaAlert } from './alert';

/**
 * La saisie du second facteur (SPEC-00-socle.md §4.2), partagée par la connexion et la re-vérification ⚿ :
 * 6 chiffres (`inputmode=numeric`, `autocomplete=one-time-code`, collage « 123 456 » accepté, envoi automatique
 * au 6ᵉ chiffre), ou un code de secours.
 */
@Component({
  selector: 'ea-otp-code-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert],
  template: `
    <form class="form" (submit)="submit($event)" novalidate>
      @if (error(); as message) {
        <ea-alert kind="error">{{ message }}</ea-alert>
      }
      @if (recovery()) {
        <label class="field">
          <span class="field__label">Code de secours</span>
          <input
            class="input"
            name="recovery"
            autocomplete="off"
            autocapitalize="characters"
            spellcheck="false"
            placeholder="ABCDE-FGHJK"
            [value]="value()"
            (input)="value.set($any($event.target).value)"
          />
          <span class="field__hint">Chaque code de secours ne sert qu’une fois.</span>
        </label>
      } @else {
        <label class="field">
          <span class="field__label">Code de l’application d’authentification</span>
          <input
            class="input input--code"
            name="code"
            inputmode="numeric"
            autocomplete="one-time-code"
            maxlength="9"
            placeholder="123 456"
            [value]="value()"
            (input)="typed($any($event.target).value)"
          />
          <span class="field__hint">Les 6 chiffres affichés maintenant par l’application.</span>
        </label>
      }
      <button
        class="btn btn--primary btn--block"
        type="submit"
        [class.is-loading]="busy()"
        [disabled]="busy()"
      >
        {{ submitLabel() }}
      </button>
      <button type="button" class="btn btn--ghost btn--sm" (click)="toggle()">
        {{ recovery() ? 'Utiliser le code de l’application' : 'Utiliser un code de secours' }}
      </button>
    </form>
  `,
})
export class EaOtpCodeForm {
  readonly submitLabel = input('Vérifier');
  readonly busy = input(false);
  /** Message d'erreur déjà traduit (code faux, verrouillage…). */
  readonly error = input<string | null>(null);
  readonly submitted = output<OtpCodeRequest>();

  protected readonly recovery = signal(false);
  protected readonly value = signal('');
  protected readonly localError = signal<string | null>(null);

  protected typed(raw: string): void {
    this.value.set(raw);
    if (totpDigits(raw) && !this.busy()) this.emit();
  }

  protected toggle(): void {
    this.recovery.update((r) => !r);
    this.value.set('');
  }

  protected submit(event: Event): void {
    event.preventDefault();
    if (!this.busy()) this.emit();
  }

  private emit(): void {
    if (this.recovery()) {
      const code = recoveryCode(this.value());
      if (code) this.submitted.emit({ recoveryCode: code });
    } else {
      const code = totpDigits(this.value());
      if (code) this.submitted.emit({ code });
    }
  }

  /** Après un code refusé : champ vidé pour la saisie suivante. */
  clear(): void {
    this.value.set('');
  }
}
