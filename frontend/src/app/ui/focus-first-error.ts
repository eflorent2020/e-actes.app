import { Directive, ElementRef, HostListener, inject } from '@angular/core';

/**
 * Sur un formulaire refusé à l'envoi, le focus va au premier champ en erreur (`aria-invalid="true"`) : son
 * message (aria-describedby) est lu aussitôt, au lieu de laisser le focus sur le bouton (WCAG 3.3.1).
 */
@Directive({ selector: 'form[eaFocusFirstError]' })
export class EaFocusFirstError {
  private readonly form = inject<ElementRef<HTMLFormElement>>(ElementRef);

  @HostListener('submit')
  protected onSubmit(): void {
    // après le rendu des erreurs (markAllAsTouched → aria-invalid)
    requestAnimationFrame(() => {
      const first = this.form.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]');
      first?.focus();
    });
  }
}
