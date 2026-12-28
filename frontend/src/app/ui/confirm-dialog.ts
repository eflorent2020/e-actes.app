import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

/**
 * Confirmation d'une action destructive (SPEC-00-socle.md §5, `ea-confirm-dialog`) : rappelle l'objet et la
 * conséquence (contenu projeté) ; `typeToConfirm` exige de saisir un mot pour les suppressions irréversibles.
 * `<dialog>` natif : focus piégé, Échap ferme, le focus revient à l'élément d'origine.
 */
@Component({
  selector: 'ea-confirm-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog #dialog class="ea-dialog" [attr.aria-labelledby]="id + '-title'" (close)="onClose()">
      <form class="ea-dialog__body" method="dialog" (submit)="submit($event)">
        <h2 class="ea-dialog__title" [id]="id + '-title'">{{ title() }}</h2>
        <div><ng-content /></div>
        @if (typeToConfirm(); as word) {
          <label class="field">
            <span class="field__label">Pour confirmer, saisissez « {{ word }} »</span>
            <input
              class="input"
              autocomplete="off"
              [value]="typed()"
              (input)="typed.set($any($event.target).value)"
            />
          </label>
        }
        <div class="ea-dialog__actions">
          <button type="button" class="btn btn--secondary" (click)="close()">Annuler</button>
          <button
            type="submit"
            [class]="danger() ? 'btn btn--danger' : 'btn btn--primary'"
            [disabled]="!ready() || busy()"
          >
            {{ confirmLabel() }}
          </button>
        </div>
      </form>
    </dialog>
  `,
})
export class EaConfirmDialog {
  readonly title = input.required<string>();
  readonly confirmLabel = input('Confirmer');
  readonly danger = input(true);
  /** Le mot à saisir avant de confirmer (null : un clic suffit). */
  readonly typeToConfirm = input<string | null>(null);
  /** Ouvert ou fermé, piloté par le parent. */
  readonly open = input(false);
  readonly busy = input(false);

  readonly confirmed = output<void>();
  readonly cancelled = output<void>();

  protected readonly id = `confirm-${Math.random().toString(36).slice(2, 8)}`;
  protected readonly typed = signal('');
  protected readonly ready = computed(() => {
    const word = this.typeToConfirm();
    return !word || this.typed().trim().toLowerCase() === word.toLowerCase();
  });

  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  constructor() {
    effect(() => {
      const el = this.dialog().nativeElement;
      if (this.open() && !el.open) {
        this.typed.set('');
        el.showModal?.();
      } else if (!this.open() && el.open) {
        el.close();
      }
    });
  }

  protected submit(event: Event): void {
    event.preventDefault();
    if (this.ready() && !this.busy()) this.confirmed.emit();
  }

  protected close(): void {
    this.dialog().nativeElement.close();
  }

  protected onClose(): void {
    if (this.open()) this.cancelled.emit();
  }
}
