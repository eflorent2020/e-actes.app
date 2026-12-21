import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

/**
 * Écrin des pages de compte : une carte centrée dans la nuit violacée, la gemme au-dessus,
 * le titre et le chapô projetés (comme ea-page-hero), les liens croisés sous la carte.
 */
@Component({
  selector: 'ea-auth-shell',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <section class="auth">
      <div class="auth__inner">
        <a class="auth__brand" routerLink="/" aria-label="e-actes.app, accueil">
          <img src="/brand/logo.svg" alt="" width="46" height="46" />
        </a>
        <div class="auth-card">
          <p class="eyebrow">{{ eyebrow() }}</p>
          <h1 class="auth-card__title"><ng-content select="[heading]" /></h1>
          <p class="auth-card__lede"><ng-content select="[lede]" /></p>
          <ng-content />
        </div>
        <p class="auth__foot"><ng-content select="[foot]" /></p>
      </div>
    </section>
  `,
})
export class AuthShell {
  readonly eyebrow = input('Votre compte');
}
