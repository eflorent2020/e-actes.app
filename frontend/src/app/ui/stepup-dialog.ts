import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  effect,
  inject,
  signal,
  viewChild,
} from '@angular/core';

import type { OtpCodeRequest } from '../api/types';
import { authErrorMessage } from '../auth/auth-errors';
import { StepUp } from '../state/step-up';
import { EaOtpCodeForm } from './otp-code-form';

/**
 * Le dialogue de re-vérification ⚿ (SPEC-00-socle.md §4.3, `ea-stepup-dialog`), monté une fois dans App : il
 * s'ouvre quand l'intercepteur reçoit `403 STEP_UP_REQUIRED`, résume l'action, demande le code, puis la requête
 * d'origine est rejouée. Échap ou « Annuler » : l'action est abandonnée.
 */
@Component({
  selector: 'ea-stepup-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaOtpCodeForm],
  template: `
    <dialog #dialog class="ea-dialog" aria-labelledby="stepup-title" (close)="onClose()">
      <div class="ea-dialog__body">
        <h2 class="ea-dialog__title" id="stepup-title">Confirmez avec votre application</h2>
        <p>
          <strong>{{ stepUp.prompt()?.action }}</strong> — cette action demande un code de votre
          application d’authentification.
        </p>
        <ea-otp-code-form
          submitLabel="Confirmer l’action"
          [busy]="busy()"
          [error]="error()"
          (submitted)="verify($event)"
        />
        <p class="field__hint">
          Tous les administrateurs sont prévenus par email de cette action. Le code vaut 5 minutes
          pour les actions suivantes.
        </p>
        <div class="ea-dialog__actions">
          <button type="button" class="btn btn--secondary" (click)="close()">Annuler</button>
        </div>
      </div>
    </dialog>
  `,
})
export class EaStepUpDialog {
  protected readonly stepUp = inject(StepUp);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');
  private readonly form = viewChild(EaOtpCodeForm);

  constructor() {
    effect(() => {
      const el = this.dialog().nativeElement;
      const open = this.stepUp.prompt() !== null;
      if (open && !el.open) {
        this.error.set(null);
        el.showModal?.();
      } else if (!open && el.open) {
        el.close();
      }
    });
  }

  protected verify(code: OtpCodeRequest): void {
    this.busy.set(true);
    this.error.set(null);
    this.stepUp.verify(code).subscribe({
      next: () => this.busy.set(false),
      error: (err) => {
        this.busy.set(false);
        this.form()?.clear();
        this.error.set(authErrorMessage(err));
      },
    });
  }

  protected close(): void {
    this.dialog().nativeElement.close();
  }

  /** Fermé sans code (Échap, Annuler) : la demande est abandonnée. */
  protected onClose(): void {
    if (this.stepUp.prompt()) this.stepUp.cancel();
  }
}
