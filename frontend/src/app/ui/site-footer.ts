import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { BrandLogo } from './brand-logo';
import { EaIcon } from './icon';
import { parseLink } from './link';
import { FOOTER_COLUMNS, HOST, HOST_TRUST, LINKS, SITE } from '../content/site';
import { ROUTES } from '../routes';

@Component({
  selector: 'ea-site-footer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon, BrandLogo],
  template: `
    <footer class="site-footer">
      <div class="wrap">
        <div class="site-footer__top">
          <div class="site-footer__brand">
            <ea-brand-logo />
            <p>{{ site.description }}</p>
            <p class="footer-note">
              Aucune publicité, aucun cookie de suivi, aucune télémétrie dans l’application.
              L’audience de ce site est mesurée sans cookie ni données personnelles
              (<a href="https://www.simpleanalytics.com/gdpr-compliance" rel="noopener">Simple Analytics</a>).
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

        <section class="site-footer__trust" aria-labelledby="footer-trust-title">
          <div class="site-footer__trust-text">
            <h2 id="footer-trust-title">
              <ea-icon name="shield" [size]="16" /> Hébergement certifié
            </h2>
            <p>
              Le service est hébergé en France par {{ host.short }}, sur une infrastructure 100 %
              européenne. Les certifications affichées sont celles de l’hébergeur ; nos propres
              engagements figurent dans notre accord de traitement des données.
            </p>
            <p class="site-footer__trust-links">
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

        <div class="site-footer__bottom">
          <a
            class="license-badge"
            [routerLink]="ROUTES.licence"
            aria-label="Lire la licence GNU GPL v3 du code source"
          >
            <img src="/licence/gplv3.png" alt="" width="127" height="51" loading="lazy" decoding="async" />
            <span>
              Logiciel libre sous <abbr title="GNU General Public License, version 3">GPLv3</abbr><br />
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
  protected readonly trust = HOST_TRUST;
  protected readonly host = { short: HOST.name.replace(/ SAS$/, '') };
  protected readonly ROUTES = ROUTES;
  protected readonly year = 2026;
  protected readonly columns = FOOTER_COLUMNS.map((column) => ({
    ...column,
    links: column.links.map((link) => ({ label: link.label, ...parseLink(link.path) })),
  }));
}
