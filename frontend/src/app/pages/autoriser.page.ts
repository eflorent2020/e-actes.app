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

import { EaAlert } from '../ui/alert';
import { AuthShell } from '../ui/auth-shell';
import { EaField } from '../ui/field';
import { EaIcon } from '../ui/icon';
import type { AuthorizationPreview } from '../auth/api';
import { AuthService } from '../auth/auth.service';
import { authErrorMessage } from '../auth/auth-errors';
import { authorizationRequestOf, defaultDeviceName, resourceLabel } from '../auth/authorize';
import { ROUTES } from '../routes';

export const routeMeta: RouteMeta = {
  title: 'Autoriser l’application · e-actes.app',
  meta: [
    {
      name: 'description',
      content: 'Autoriser l’application de bureau à utiliser votre compte e-actes.app.',
    },
    { name: 'robots', content: 'noindex, nofollow' },
  ],
};

/**
 * Consentement de l'app de bureau (DESIGN.md §1, étape 4). L'app ouvre cette page dans le navigateur
 * du système avec la demande OAuth en paramètres. Sans session : connexion d'abord (?retour= ramène
 * ici). Avec session : POST /api/oauth/authorize/check (la demande est-elle valide, que demande-t-elle ?),
 * puis, au clic seulement, POST /api/oauth/authorize et location.href = redirectTo (127.0.0.1, l'app).
 */
@Component({
  selector: 'ea-autoriser',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, AuthShell, EaAlert, EaField, EaIcon],
  template: `
    <ea-auth-shell eyebrow="Votre compte">
      <span heading>
        @if (sent()) {
          Retour à l’application
        } @else {
          Autoriser l’application
        }
      </span>
      <span lede>
        @if (sent()) {
          Votre navigateur rend la main à l’application. Vous pouvez fermer cet onglet.
        } @else if (preview(); as p) {
          {{ p.clientName }} demande à utiliser votre compte {{ email() }} sur ce poste.
        } @else {
          Une application de bureau demande l’accès à votre compte.
        }
      </span>

      @if (!request()) {
        <div class="sent">
          <span class="sent__icon sent__icon--warn"><ea-icon name="alert" [size]="26" /></span>
          <p>
            Ce lien d’autorisation est incomplet. Relancez la connexion depuis l’application
            (réglages → Compte e-actes.app → Se connecter).
          </p>
        </div>
      } @else if (error(); as message) {
        <ea-alert kind="error">{{ message }}</ea-alert>
      } @else if (sent()) {
        <div class="sent">
          <span class="sent__icon sent__icon--ok"><ea-icon name="seal" [size]="26" /></span>
          <p>Revenez dans l’application : la connexion s’y termine.</p>
        </div>
      } @else if (preview(); as p) {
        <div class="form">
          <p>L’application pourra utiliser, en votre nom :</p>
          <ul>
            @for (uri of p.resources; track uri) {
              <li>
                <strong>{{ label(uri).title }}</strong>
                @if (label(uri).detail) {
                  — {{ label(uri).detail }}
                }
                @if (p.unavailable?.includes(uri)) {
                  <em class="unavailable">(pas encore incluse dans votre offre : elle fonctionnera dès qu’elle le sera, sans nouvelle autorisation)</em>
                }
              </li>
            }
          </ul>
          @if (p.alreadyConnected) {
            <ea-alert kind="info"
              >Ce poste est déjà autorisé : cette autorisation complète et prolonge la sienne.</ea-alert
            >
          }
          <ea-field
            label="Nom de l’appareil"
            id="deviceName"
            [control]="deviceName"
            autocomplete="off"
            placeholder="Cabinet Dupont — PC-ACCUEIL"
          />
          <p class="xs mute-3">
            Le nom sous lequel ce poste apparaîtra dans la liste de vos appareils. Aucun mot de
            passe n’est transmis à l’application ; vous pourrez retirer cet appareil à tout moment.
          </p>
          <button
            type="button"
            class="btn btn--primary btn--block btn--lg"
            (click)="decide(true)"
            [class.is-loading]="busy()"
            [disabled]="busy()"
          >
            Autoriser
            <ea-icon name="check" [size]="16" />
          </button>
          <button
            type="button"
            class="btn btn--secondary btn--block"
            (click)="decide(false)"
            [disabled]="busy()"
          >
            Refuser
          </button>
        </div>
      } @else {
        <p class="xs mute-3">Vérification de la demande…</p>
      }

      <span foot>Ce n’est pas vous ? <a [routerLink]="ROUTES.accueil">Quitter cette page</a></span>
    </ea-auth-shell>
  `,
})
export default class AutoriserPage {
  protected readonly ROUTES = ROUTES;

  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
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
      this.auth.checkAuthorization(request).subscribe({
        next: (p) => this.preview.set(p),
        error: (err) => this.error.set(authErrorMessage(err)),
      });
    });
  }

  protected label(uri: string): { title: string; detail: string } {
    return resourceLabel(uri);
  }

  /** Au clic seulement : la décision, puis le navigateur part vers l'app (127.0.0.1). */
  protected decide(approve: boolean): void {
    const request = this.request();
    if (!request || this.busy()) return;
    this.busy.set(true);
    this.error.set(null);
    const deviceName = this.deviceName.value.trim().slice(0, 64) || undefined;
    this.auth.authorize({ ...request, approve, deviceName }).subscribe({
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
