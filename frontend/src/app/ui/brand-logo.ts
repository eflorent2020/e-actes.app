import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

/** La gemme de marque et le nom, partagés par l’en-tête et le pied. */
@Component({
  selector: 'ea-brand-logo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <a class="logo" routerLink="/" aria-label="alex-app.fr, accueil">
      <span class="logo__mark">
        <img src="/brand/logo.svg" alt="" width="34" height="34" />
      </span>
      <span class="logo__text">
        <span class="logo__name">Alex</span>
      </span>
    </a>
  `,
})
export class BrandLogo {}
