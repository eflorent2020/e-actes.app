import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter, map, startWith } from 'rxjs';

import { SiteFooter } from './ui/site-footer';
import { EaStepUpDialog } from './ui/stepup-dialog';
import { SiteHeader } from './ui/site-header';

@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, SiteHeader, SiteFooter, EaStepUpDialog],
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      min-height: 100vh;
    }
    main {
      flex: 1 1 auto;
    }
    main:focus {
      outline: none;
    }
  `,
  template: `
    <!-- La page courante + #contenu : avec <base href="/">, « #contenu » seul menait à l'accueil. -->
    <a class="skip-link" [href]="skipHref()" (click)="skip($event)">Aller au contenu principal</a>
    @if (!appScreen()) {
      <ea-site-header />
    }
    <main id="contenu" tabindex="-1">
      <router-outlet />
    </main>
    @if (!appScreen() && !console()) {
      <ea-site-footer />
    }
    @if (console()) {
      <!-- Re-vérification ⚿ (src/app/state/step-up.ts) : un seul dialogue pour toute la console. -->
      <ea-stepup-dialog />
    }
  `,
})
export class App {
  private readonly router = inject(Router);
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects),
      startWith(this.router.url),
    ),
    { initialValue: this.router.url },
  );

  protected readonly skipHref = computed(() => this.url().split('#')[0].split('?')[0] + '#contenu');

  /** Le contenu principal reçoit le focus (sans navigation du routeur) : la tabulation repart de là. */
  protected skip(event: MouseEvent): void {
    const main = document.getElementById('contenu');
    if (!main) return;
    event.preventDefault();
    main.focus();
    main.scrollIntoView();
  }

  /** Écrans d'application (consentement de l'app de bureau) : sans l'en-tête ni le pied du site. */
  protected readonly appScreen = computed(() => this.url().startsWith('/autoriser'));
  /** Console d'administration : pleine largeur, sans le pied de page du site. */
  protected readonly console = computed(() => /^\/admin(\/|\?|$)/.test(this.url()));
}
