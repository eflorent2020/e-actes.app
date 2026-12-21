import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../ui/alert';
import { AuthShell } from '../../ui/auth-shell';
import { EaIcon } from '../../ui/icon';
import { AuthService } from '../../auth/auth.service';
import { authErrorMessage, problemOf } from '../../auth/auth-errors';
import { isToken, safeReturnUrl } from '../../auth/validators';
import { ROUTES } from '../../routes';

export const routeMeta: RouteMeta = {
  title: 'Confirmer votre adresse · e-actes.app',
  meta: [
    { name: 'description', content: 'Confirmez votre adresse email pour activer votre compte.' },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/**
 * La page du lien email de confirmation (?token=…). POST /api/auth/verify-email uniquement au
 * clic (les scanners de messagerie prefetchent les liens) ; le succès ouvre la session.
 */
@Component({
  selector: 'ea-confirmer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, AuthShell, EaAlert, EaIcon],
  template: `
    <ea-auth-shell eyebrow="Votre compte">
      <span heading>
        @if (done()) {
          Adresse confirmée
        } @else {
          Confirmer votre adresse
        }
      </span>
      <span lede>
        @if (done()) {
          Bienvenue, {{ doneEmail() }}. Votre compte est actif.
        } @else {
          Dernière étape : un clic, et votre compte est activé.
        }
      </span>

      @if (!tokenOk() || invalidLink()) {
        <div class="sent">
          <span class="sent__icon sent__icon--warn"><ea-icon name="alert" [size]="26" /></span>
          <p>
            Ce lien n’est pas valide. Il a peut-être expiré — il vaut <strong>48 h</strong> — ou a
            déjà servi. Connectez-vous pour en demander un nouveau.
          </p>
          <a class="btn btn--primary btn--block" [routerLink]="ROUTES.connexion">
            Se connecter
            <ea-icon name="arrow-right" [size]="16" />
          </a>
        </div>
      } @else if (done()) {
        <div class="sent">
          <span class="sent__icon sent__icon--ok"><ea-icon name="seal" [size]="26" /></span>
          <p>
            Vous êtes connecté. Autorisez l’app de bureau quand elle vous le demandera, et retrouvez
            vos services e-actes.
          </p>
          <a class="btn btn--primary btn--block" [routerLink]="continueUrl()">
            Continuer
            <ea-icon name="arrow-right" [size]="16" />
          </a>
        </div>
      } @else {
        <div class="form">
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          <button
            type="button"
            class="btn btn--primary btn--block btn--lg"
            (click)="confirm()"
            [class.is-loading]="busy()"
            [disabled]="busy()"
          >
            Confirmer mon adresse
            <ea-icon name="check" [size]="16" />
          </button>
          <p class="xs mute-3">Ce bouton consomme le lien de l’email : il ne sert qu’une fois.</p>
        </div>
      }

      <span foot
        >Un problème ? <a [routerLink]="ROUTES.connexion">Se connecter</a> ou
        <a [routerLink]="ROUTES.inscription">créer un compte</a></span
      >
    </ea-auth-shell>
  `,
})
export default class ConfirmerPage {
  protected readonly ROUTES = ROUTES;

  /** Le jeton du lien email, lié depuis l'URL (?token=…) par withComponentInputBinding. */
  readonly token = input('');
  readonly retour = input('');

  protected readonly tokenOk = computed(() => isToken(this.token()));
  protected readonly continueUrl = computed(() => safeReturnUrl(this.retour()));

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly done = signal(false);
  protected readonly doneEmail = signal('');
  protected readonly invalidLink = signal(false);

  private readonly auth = inject(AuthService);

  protected confirm(): void {
    this.error.set(null);
    this.busy.set(true);
    this.auth.verifyEmail(this.token()).subscribe({
      next: (account) => {
        this.doneEmail.set(account.email);
        this.done.set(true);
        this.busy.set(false);
      },
      error: (err) => {
        this.busy.set(false);
        if (problemOf(err)?.code === 'INVALID_TOKEN') {
          this.invalidLink.set(true);
          return;
        }
        this.error.set(authErrorMessage(err));
      },
    });
  }
}
