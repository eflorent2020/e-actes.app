import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { BrandLogo } from './brand-logo';
import { EaHostTrust } from './host-trust';
import { EaIcon } from './icon';
import { parseLink } from './link';
import { FOOTER_COLUMNS, LINKS, SITE } from '../content/site';
import { ROUTES } from '../routes';

@Component({
  selector: 'ea-site-footer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon, BrandLogo, EaHostTrust],
  template: `
    <footer class="site-footer">
      <div class="wrap">
        <div class="site-footer__top">
          <div class="site-footer__brand">
            <ea-brand-logo />
            <p>{{ site.description }}</p>
            <p class="footer-note">
              Aucune publicité, aucun cookie de suivi, aucune télémétrie dans l’application.
              L’audience de ce site est mesurée sans cookie ni données personnelles (<a
                href="https://www.simpleanalytics.com/gdpr-compliance"
                rel="noopener"
                >Simple Analytics</a
              >).
            </p>
          </div>

          @for (column of columns; track column.title) {
            <div>
              <h2>{{ column.title }}</h2>
              <ul>
                @for (link of column.links; track link.label) {
                  <li>
                    @if (link.external) {
                      <a [href]="link.route" rel="noopener">
                        {{ link.label }} <ea-icon name="external" [size]="13" />
                      </a>
                    } @else {
                      <a [routerLink]="link.route" [fragment]="link.fragment">{{ link.label }}</a>
                    }
                  </li>
                }
              </ul>
            </div>
          }
        </div>

        <ea-host-trust class="site-footer__trust" titleId="footer-trust-title" [region]="false" />

        <div class="site-footer__bottom">
          <a
            class="license-badge"
            [routerLink]="ROUTES.licence"
          >
            <img
              src="/licence/agplv3.png"
              alt=""
              width="155"
              height="51"
              loading="lazy"
              decoding="async"
            />
            <span>
              Logiciel libre sous <abbr title="GNU Affero General Public License, version 3">AGPLv3</abbr
              ><br />
              <span class="license-badge__cta">Lire la licence</span>
            </span>
          </a>
          <p class="site-footer__copy">
            © {{ year }} Alex · {{ site.domain }}. Obsidian est une marque de Dynalist Inc., sans
            lien avec Alex.
          </p>
          <ul class="site-footer__legal">
            <li><a [routerLink]="ROUTES.mentionsLegales">Mentions légales</a></li>
            <li><a [routerLink]="ROUTES.conditionsGenerales">Conditions générales</a></li>
            <li><a [routerLink]="ROUTES.accessibilite">Accessibilité : WCAG 2.2 AA visé</a></li>
            <li><a [routerLink]="ROUTES.confidentialite">Confidentialité</a></li>
            <li>
              <a [href]="'mailto:' + links.mail.contact">{{ links.mail.contact }}</a>
            </li>
          </ul>
        </div>
      </div>
    </footer>
  `,
})
export class SiteFooter {
  protected readonly site = SITE;
  protected readonly links = LINKS;
  protected readonly ROUTES = ROUTES;
  protected readonly year = 2026;
  protected readonly columns = FOOTER_COLUMNS.map((column) => ({
    ...column,
    links: column.links.map((link) => ({ label: link.label, ...parseLink(link.path) })),
  }));
}
