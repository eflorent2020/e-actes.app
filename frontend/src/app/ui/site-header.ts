import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  afterNextRender,
  inject,
  signal,
} from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { filter } from 'rxjs';

import { EaIcon } from './icon';
import { BrandLogo } from './brand-logo';
import { AccountMenu } from './account-menu';
import { NAV } from '../content/site';
import { AuthService } from '../auth/auth.service';
import { ROUTES } from '../routes';

/** En-tête collant : marque, quatre entrées, un seul appel à l’action. Menu déroulant sous 1040px. */
@Component({
  selector: 'ea-site-header',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, RouterLinkActive, EaIcon, BrandLogo, AccountMenu],
  template: `
    <header class="site-header" [class.is-scrolled]="scrolled()">
      <div class="wrap">
        <div class="site-header__bar">
          <ea-brand-logo />

          <nav class="site-header__nav" aria-label="Navigation principale">
            @for (item of nav; track item.path) {
              <a class="navlink" [routerLink]="item.path" routerLinkActive="is-active">{{
                item.label
              }}</a>
            }
          </nav>

          <div class="site-header__actions">
            @if (auth.account(); as account) {
              <ea-account-menu [account]="account" />
            } @else {
              <a class="btn btn--ghost btn--sm" [routerLink]="ROUTES.connexion">Connexion</a>
            }
            <a class="btn btn--primary btn--sm" [routerLink]="ROUTES.demarrer">
              Installer l’application
              <ea-icon name="arrow-right" [size]="15" />
            </a>
          </div>

          <button
            type="button"
            class="menu-btn"
            (click)="open.set(!open())"
            [attr.aria-expanded]="open()"
            aria-controls="menu-mobile"
            [attr.aria-label]="open() ? 'Fermer le menu' : 'Ouvrir le menu'"
          >
            <ea-icon [name]="open() ? 'close' : 'menu'" [size]="20" />
          </button>
        </div>

        @if (open()) {
          <nav class="mobile-nav" id="menu-mobile" aria-label="Navigation mobile">
            @for (item of nav; track item.path) {
              <a [routerLink]="item.path" routerLinkActive="is-active">
                {{ item.label }}
                <ea-icon name="arrow-right" [size]="16" />
              </a>
            }
            <div class="mobile-nav__actions">
              @if (auth.account(); as account) {
                <p class="mobile-nav__account">
                  <ea-icon name="mail" [size]="16" /> {{ account.email }}
                </p>
                <a class="btn btn--secondary btn--block" [routerLink]="ROUTES.compte">
                  <ea-icon name="briefcase" [size]="16" /> Mon compte
                </a>
                <button type="button" class="btn btn--secondary btn--block" (click)="logout()">
                  <ea-icon name="logout" [size]="16" /> Se déconnecter
                </button>
              } @else {
                <a class="btn btn--secondary btn--block" [routerLink]="ROUTES.connexion"
                  >Connexion</a
                >
              }
              <a class="btn btn--primary btn--block" [routerLink]="ROUTES.demarrer"
                >Installer l’application</a
              >
            </div>
          </nav>
        }
      </div>
    </header>
  `,
})
export class SiteHeader {
  protected readonly ROUTES = ROUTES;
  protected readonly nav = NAV;
  protected readonly open = signal(false);
  protected readonly scrolled = signal(false);
  protected readonly auth = inject(AuthService);

  constructor() {
    const router = inject(Router);
    const destroyRef = inject(DestroyRef);

    afterNextRender(() => {
      const onScroll = () => this.scrolled.set(window.scrollY > 8);
      onScroll();
      window.addEventListener('scroll', onScroll, { passive: true });
      const nav = router.events
        .pipe(filter((e) => e instanceof NavigationEnd))
        .subscribe(() => this.open.set(false));
      destroyRef.onDestroy(() => {
        window.removeEventListener('scroll', onScroll);
        nav.unsubscribe();
      });
    });
  }

  protected logout(): void {
    this.open.set(false);
    this.auth.logout().subscribe();
  }
}
