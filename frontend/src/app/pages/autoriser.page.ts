import {
  ChangeDetectionStrategy,
  Component,
  PLATFORM_ID,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import type { AuthorizationPreview } from '../auth/api';
import { AuthService } from '../auth/auth.service';
import { AuthApi } from '../api/auth.api';
import { authErrorMessage } from '../auth/auth-errors';
import { authorizationRequestOf, defaultDeviceName, resourceLabel } from '../auth/authorize';
import { ROUTES } from '../routes';

export const routeMeta: RouteMeta = {
  title: 'Autoriser l’application · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Autoriser l’application de bureau à utiliser votre compte alex-app.fr.',
    },
    { name: 'robots', content: 'noindex, nofollow' },
  ],
};

/**
 * Consentement de l'app de bureau (DESIGN.md §1, étape 4). Présentation d'application, pas de site : panneau
 * sobre, sans en-tête ni pied du site (app.ts), permissions en une ligne chacune (le détail au survol). L'app ouvre cette page dans le navigateur
 * du système avec la demande OAuth en paramètres. Sans session : connexion d'abord (?retour= ramène
 * ici). Avec session : POST /api/oauth/authorize/check (la demande est-elle valide, que demande-t-elle ?),
 * puis, au clic seulement, POST /api/oauth/authorize et location.href = redirectTo (127.0.0.1, l'app).
 */
@Component({
  selector: 'ea-autoriser',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, EaIcon],
  template: `
    <section class="consent">
      <div class="consent__panel">
        <header class="consent__bar">
          <a class="consent__brand" [routerLink]="ROUTES.accueil">
            <img src="/brand/logo.svg" alt="" width="20" height="20" /> alex-app.fr
          </a>
          @if (email()) {
            <span class="consent__account">{{ email() }}</span>
          }
        </header>

        <!-- pré-rendu (sans paramètres d'URL) : « Vérification de la demande… », jamais « Lien incomplet », qui
             clignotait avant que le navigateur ne lise la vraie demande -->
        @if (browser && !request()) {
          <div class="consent__body">
            <h1 class="consent__title">Lien incomplet</h1>
            <p class="consent__text">
              Relancez la connexion depuis l’application : Réglages → Compte alex-app.fr → Se
              connecter.
            </p>
          </div>
        } @else if (sent()) {
          <div class="consent__body">
            <h1 class="consent__title">
              <ea-icon name="check" [size]="18" /> Autorisation transmise
            </h1>
            <p class="consent__text">Revenez dans l’application. Vous pouvez fermer cet onglet.</p>
          </div>
        } @else if (error(); as message) {
          <div class="consent__body">
            <h1 class="consent__title">Autorisation impossible</h1>
            <p class="consent__text consent__text--error">{{ message }}</p>
          </div>
        } @else if (preview(); as p) {
          <div class="consent__body">
            <h1 class="consent__title">Autoriser {{ p.clientName }}</h1>
            <p class="consent__text">
              Accès à votre compte depuis ce poste
              @if (p.alreadyConnected) {
                — déjà autorisé, l’accès est prolongé
              }
            </p>

            <ul class="consent__scopes">
              @for (uri of p.resources; track uri) {
                <li [title]="label(uri).detail">
                  <ea-icon [name]="icon(uri)" [size]="16" />
                  <span class="consent__scope">{{ label(uri).title }}</span>
                  @if (p.unavailable?.includes(uri)) {
                    <span
                      class="consent__tag"
                      title="Fonctionnera dès qu’il sera inclus, sans nouvelle autorisation"
                      >hors offre</span
                    >
                  }
                </li>
              }
            </ul>

            <label class="consent__device">
              <span>Nom de l’appareil</span>
              <input class="input" [formControl]="deviceName" autocomplete="off" maxlength="64" />
            </label>
          </div>

          <footer class="consent__actions">
            <span class="consent__note"
              >Aucun mot de passe transmis · révocable depuis votre compte</span
            >
            <button
              type="button"
              class="btn btn--secondary"
              (click)="decide(false)"
              [disabled]="busy()"
            >
              Refuser
            </button>
            <button
              type="button"
              class="btn btn--primary"
              (click)="decide(true)"
              [class.is-loading]="busy()"
              [disabled]="busy()"
            >
              Autoriser
            </button>
          </footer>
        } @else {
          <div class="consent__body">
            <p class="consent__text">Vérification de la demande…</p>
          </div>
        }
      </div>
    </section>
  `,
})
export default class AutoriserPage {
  protected readonly ROUTES = ROUTES;

  private readonly auth = inject(AuthService);
  private readonly authApi = inject(AuthApi);
  private readonly router = inject(Router);
  protected readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly query = toSignal(inject(ActivatedRoute).queryParamMap);

  /** La demande de l'URL (null : paramètre manquant ; pré-rendu : pas de requête du tout). */
  protected readonly request = computed(() => {
    const q = this.query();
    return q ? authorizationRequestOf(q) : null;
  });
  protected readonly email = computed(() => this.auth.account()?.email ?? '');

  protected readonly preview = signal<AuthorizationPreview | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly sent = signal(false);
  protected readonly deviceName = new FormControl('Obsidian', { nonNullable: true });
  private nameProposed = false;

  private checking = false;

  constructor() {
    // nom proposé par l'app (« coffre — poste »), sinon « Obsidian — <système> » ; une fois, puis libre
    effect(() => {
      const q = this.query();
      if (!this.browser || !q || this.nameProposed) return;
      this.nameProposed = true;
      this.deviceName.setValue(defaultDeviceName(q, navigator.userAgent));
    });
    effect(() => {
      const request = this.request();
      if (!this.browser || !request || !this.auth.checked()) return;
      if (!this.auth.account()) {
        // pas de session : connexion, puis retour ici avec la même demande
        void this.router.navigate([ROUTES.connexion], { queryParams: { retour: this.router.url } });
        return;
      }
      if (this.checking || this.preview() || this.error()) return;
      this.checking = true;
      this.authApi.checkAuthorization(request).subscribe({
        next: (p) => this.preview.set(p),
        error: (err) => this.error.set(authErrorMessage(err)),
      });
    });
  }

  protected label(uri: string): { title: string; detail: string } {
    return resourceLabel(uri);
  }

  /** Icône d'un service demandé. */
  protected icon(uri: string): string {
    if (uri.includes('ocr')) return 'scan';
    if (uri.includes('mcp')) return 'landmark';
    if (uri.endsWith('/backup')) return 'cloud';
    if (uri.endsWith('/account')) return 'file';
    return 'check';
  }

  /** Au clic seulement : la décision, puis le navigateur part vers l'app (127.0.0.1). */
  protected decide(approve: boolean): void {
    const request = this.request();
    if (!request || this.busy()) return;
    this.busy.set(true);
    this.error.set(null);
    const deviceName = this.deviceName.value.trim().slice(0, 64) || undefined;
    this.authApi.authorize({ ...request, approve, deviceName }).subscribe({
      next: ({ redirectTo }) => {
        this.sent.set(true);
        window.location.href = redirectTo;
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(authErrorMessage(err));
      },
    });
  }
}
