import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  afterNextRender,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { NavigationEnd, Router, RouterLink } from '@angular/router';
import { filter } from 'rxjs';

import { EaIcon } from './icon';
import type { Account } from '../auth/api';
import { AuthService } from '../auth/auth.service';
import { initialsOf } from '../auth/validators';
import { ROUTES } from '../routes';

/** Le compte connecté dans l'en-tête : pastille d'initiales, menu avec la déconnexion. */
@Component({
  selector: 'ea-account-menu',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon],
  template: `
    <div class="account">
      <button
        type="button"
        class="account__btn"
        (click)="open.set(!open())"
        [attr.aria-expanded]="open()"
        aria-haspopup="menu"
        [attr.aria-label]="'Menu du compte ' + account().email"
      >
        <span class="account__avatar" aria-hidden="true">{{ initials() }}</span>
        <span class="account__email">{{ account().email }}</span>
        <ea-icon name="chevron-down" [size]="14" />
      </button>
      @if (open()) {
        <div class="account__menu" role="menu" [attr.aria-label]="'Compte ' + account().email">
          <div class="account__head">
            <span class="account__avatar account__avatar--lg" aria-hidden="true">{{
              initials()
            }}</span>
            <div class="account__who">
              <p class="account__name">{{ account().email }}</p>
              <p class="account__role">{{ roleLabel() }}</p>
            </div>
          </div>
          <a class="account__item" role="menuitem" [routerLink]="ROUTES.compte">
            <ea-icon name="briefcase" [size]="17" />
            Mon compte
          </a>
          <button
            type="button"
            role="menuitem"
            class="account__item account__item--danger"
            (click)="logout()"
          >
            <ea-icon name="logout" [size]="17" />
            Se déconnecter
          </button>
        </div>
      }
    </div>
  `,
})
export class AccountMenu {
  readonly account = input.required<Account>();

  protected readonly ROUTES = ROUTES;

  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly open = signal(false);
  protected readonly initials = computed(() => initialsOf(this.account().email));
  protected readonly roleLabel = computed(() => roleLabelOf(this.account().roles));

  constructor() {
    afterNextRender(() => {
      const onPointerDown = (event: PointerEvent) => {
        const target = event.target as HTMLElement | null;
        if (this.open() && target && !target.closest('.account')) this.open.set(false);
      };
      const onKeydown = (event: KeyboardEvent) => {
        if (event.key === 'Escape') this.open.set(false);
      };
      document.addEventListener('pointerdown', onPointerDown);
      document.addEventListener('keydown', onKeydown);
      const nav = this.router.events
        .pipe(filter((e) => e instanceof NavigationEnd))
        .subscribe(() => this.open.set(false));
      this.destroyRef.onDestroy(() => {
        document.removeEventListener('pointerdown', onPointerDown);
        document.removeEventListener('keydown', onKeydown);
        nav.unsubscribe();
      });
    });
  }

  protected logout(): void {
    this.open.set(false);
    this.auth.logout().subscribe();
  }
}

function roleLabelOf(roles: readonly string[]): string {
  if (roles.includes('ADMIN')) return 'Administrateur';
  if (roles.includes('CUSTOMER')) return 'Client';
  if (roles.includes('FREEBIE')) return 'Accès offert';
  return 'Membre';
}
