import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { EaIcon } from './icon';
import { HOST, HOST_TRUST } from '../content/site';

/**
 * « Hébergement certifié » : l'hébergeur, ses certifications (logos vers le Trust Center Scaleway), notre accord de
 * traitement. Dans le pied de chaque page, et sur /tarifs sous les offres (là où se décide l'achat).
 */
@Component({
  selector: 'ea-host-trust',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon],
  template: `
    <section class="host-trust" [attr.aria-labelledby]="titleId()">
      <div class="host-trust__text">
        <h2 class="host-trust__title" [id]="titleId()">
          <ea-icon name="shield" [size]="16" /> Hébergement certifié
        </h2>
        <p>
          Le service est hébergé en France par {{ host }}, sur une infrastructure 100 % européenne.
          Les certifications affichées sont celles de l’hébergeur ; nos propres engagements figurent
          dans notre accord de traitement des données.
        </p>
        <p class="host-trust__links">
          <a [routerLink]="trust.dpa">
            Accord de traitement des données (DPA) <ea-icon name="arrow-right" [size]="13" />
          </a>
          <a [href]="trust.center" rel="noopener">
            <span lang="en">Trust Center</span> Scaleway <ea-icon name="external" [size]="13" />
          </a>
        </p>
      </div>

      <ul class="trust-badges" aria-label="Certifications de l’hébergeur">
        @for (badge of trust.badges; track badge.label) {
          <li>
            <a
              class="trust-badge"
              [href]="badge.href"
              rel="noopener"
              [attr.aria-label]="badge.label + ' — ' + badge.detail + ' (Trust Center Scaleway)'"
            >
              <span class="trust-badge__logo" [class.trust-badge__logo--pending]="badge.pending">
                @if (badge.src) {
                  <img
                    [src]="badge.src"
                    alt=""
                    [width]="badge.width"
                    [height]="badge.height"
                    loading="lazy"
                    decoding="async"
                  />
                } @else {
                  <ea-icon name="clock" [size]="22" />
                }
                @if (badge.pending) {
                  <span class="trust-badge__tag">en cours</span>
                }
              </span>
              <span class="trust-badge__label">{{ badge.label }}</span>
              <span class="trust-badge__detail">{{ badge.detail }}</span>
            </a>
          </li>
        }
      </ul>
    </section>
  `,
})
export class EaHostTrust {
  /** L'id du titre : unique dans la page (le pied et /tarifs en ont chacun un). */
  readonly titleId = input('host-trust-title');
  protected readonly trust = HOST_TRUST;
  protected readonly host = HOST.name.replace(/ SAS$/, '');
}
