import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { BrandLogo } from './brand-logo';
import { EaIcon } from './icon';
import { parseLink } from './link';
import { FOOTER_COLUMNS, LINKS, SITE } from '../content/site';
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
              (Simple Analytics).
            </p>
          </div>

          @for (column of columns; track column.title) {
            <div>
              <h4>{{ column.title }}</h4>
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

        <div class="site-footer__trust">
          <div class="site-footer__trust-text">
            <p class="site-footer__trust-title">
              Hébergé en France chez
              <a href="https://www.scaleway.com/fr/" rel="noopener">Scaleway</a>
            </p>
            <p>
              Infrastructure 100 % européenne, hors portée du US CLOUD Act, conforme au RGPD
              (UE 2016/679). Certifications ISO/IEC 27001:2022 et HDS ; qualification
              SecNumCloud en cours auprès de l’ANSSI.
            </p>
            <p class="site-footer__trust-links">
              <a
                href="https://www-uploads.scaleway.com/DPA_2024_FR_0230ccdb42.pdf"
                rel="noopener"
                title="Accord sur le traitement des données (DPA), PDF en français"
              >
                Accord de traitement des données (DPA)
                <ea-icon name="external" [size]="12" />
              </a>
              <a href="https://security.scaleway.com/" rel="noopener">
                Centre de confiance Scaleway
                <ea-icon name="external" [size]="12" />
              </a>
            </p>
          </div>
          <ul class="site-footer__badges" aria-label="Conformité et certifications de l’hébergeur">
            <li>
              <a
                href="https://security.scaleway.com/"
                rel="noopener"
                title="Conformité RGPD — infrastructure 100 % européenne"
              >
                <img src="/hebergement/gdpr.svg" alt="RGPD" width="79" height="100" loading="lazy" decoding="async" />
              </a>
            </li>
            <li>
              <a
                href="https://security.scaleway.com/"
                rel="noopener"
                title="Certification ISO/IEC 27001:2022"
              >
                <img src="/hebergement/iso.png" alt="ISO/IEC 27001" width="128" height="128" loading="lazy" decoding="async" />
              </a>
            </li>
            <li>
              <a
                href="https://security.scaleway.com/"
                rel="noopener"
                title="HDS — Hébergement de Données de Santé"
              >
                <img src="/hebergement/hds_france.png" alt="HDS" width="128" height="128" loading="lazy" decoding="async" />
              </a>
            </li>
            <li>
              <a
                href="https://security.scaleway.com/"
                rel="noopener"
                title="SecNumCloud — qualification en cours auprès de l’ANSSI"
              >
                <img src="/hebergement/secnumcloud.png" alt="SecNumCloud" width="256" height="124" loading="lazy" decoding="async" />
                <span class="site-footer__badge-tag">en qualification</span>
              </a>
            </li>
          </ul>
        </div>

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
