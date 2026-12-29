import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../ui/alert';
import { AuthShell } from '../../ui/auth-shell';
import { EaField } from '../../ui/field';
import { EaIcon } from '../../ui/icon';
import { EaOtpCodeForm } from '../../ui/otp-code-form';
import type { OtpCodeRequest } from '../../api/types';
import { toApiError } from '../../api/api-error';
import { unlockTime } from '../../auth/otp-code';
import { AuthService } from '../../auth/auth.service';
import { applyServerErrors, authErrorMessage, hasCode, problemOf } from '../../auth/auth-errors';
import { emailValidator, loginPasswordValidator, safeReturnUrl } from '../../auth/validators';
import { ROUTES } from '../../routes';
import { EaFocusFirstError } from '../../ui/focus-first-error';

export const routeMeta: RouteMeta = {
  title: 'Connexion · alex-app.fr',
  meta: [
    { name: 'description', content: 'Connectez-vous à votre compte alex-app.fr.' },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/** POST /api/auth/login ; 403 EMAIL_NOT_VERIFIED propose de renvoyer l'email de confirmation. */
@Component({
  selector: 'ea-connexion',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EaFocusFirstError,
    ReactiveFormsModule,
    RouterLink,
    AuthShell,
    EaField,
    EaAlert,
    EaIcon,
    EaOtpCodeForm,
  ],
  template: `
    <ea-auth-shell eyebrow="Votre compte">
      <span heading>{{ auth.mfaPending() ? 'Code de l’application' : 'Connexion' }}</span>
      <span lede>
        @if (auth.mfaPending()) {
          Votre compte administrateur est protégé par une double authentification. Ouvrez votre
          application d’authentification.
        } @else {
          Heureux de vous revoir. Le cabinet vous attend.
        }
      </span>
      <span foot>
        @if (auth.mfaPending()) {
          <button type="button" class="linklike" (click)="cancelMfa()">
            Se connecter avec un autre compte
          </button>
        } @else {
          Pas encore de compte ? <a [routerLink]="ROUTES.inscription">Créer un compte</a>
        }
      </span>

      @if (auth.mfaPending()) {
        <ea-otp-code-form
          submitLabel="Vérifier et continuer"
          [busy]="busy()"
          [error]="error()"
          (submitted)="verify($event)"
        />
      } @else {
        <form eaFocusFirstError class="form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          @if (unverified()) {
            <ea-alert kind="info">
              <p>Cette adresse n’est pas encore confirmée. Ouvrez l’email de bienvenue.</p>
              @if (resendState() === 'sent') {
                <p class="alert__note">
                  <ea-icon name="check" [size]="14" /> Email renvoyé, il peut prendre une minute.
                </p>
              } @else {
                <button
                  type="button"
                  class="btn btn--secondary btn--sm"
                  (click)="resendEmail()"
                  [disabled]="resendState() === 'busy'"
                >
                  {{ resendState() === 'busy' ? 'Envoi…' : 'Renvoyer l’email de confirmation' }}
                </button>
              }
            </ea-alert>
          }

          <ea-field
            label="Adresse email"
            id="email"
            type="email"
            [control]="form.controls.email"
            autocomplete="username"
            placeholder="vous@cabinet.fr"
          />
          <ea-field
            label="Mot de passe"
            id="password"
            type="password"
            [control]="form.controls.password"
            autocomplete="current-password"
            [aside]="forgotLink"
          />

          <button
            class="btn btn--primary btn--block btn--lg"
            type="submit"
            [class.is-loading]="busy()"
            [disabled]="busy()"
          >
            Se connecter
            <ea-icon name="arrow-right" [size]="16" />
          </button>
        </form>
      }
    </ea-auth-shell>
  `,
})
export default class ConnexionPage {
  protected readonly ROUTES = ROUTES;
  protected readonly forgotLink = { label: 'Mot de passe oublié ?', path: ROUTES.motDePasseOublie };

  /** ?retour=/… : la page à rejoindre après connexion (un chemin du site, jamais un autre hôte). */
  readonly retour = input('');

  protected readonly form = new FormGroup({
    email: new FormControl('', { nonNullable: true, validators: [emailValidator] }),
    password: new FormControl('', { nonNullable: true, validators: [loginPasswordValidator] }),
  });

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly unverified = signal(false);
  protected readonly resendState = signal<'idle' | 'busy' | 'sent'>('idle');

  protected readonly auth = inject(AuthService);
  private readonly codeForm = viewChild(EaOtpCodeForm);
  private readonly router = inject(Router);

  constructor() {
    // Déjà connecté (session active, ou connexion qui vient de réussir) : on ne reste pas ici.
    effect(() => {
      if (this.auth.account() && !this.auth.mfaPending()) {
        void this.router.navigateByUrl(safeReturnUrl(this.retour()));
      }
    });
  }

  protected submit(): void {
    this.error.set(null);
    this.unverified.set(false);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const { email, password } = this.form.getRawValue();
    this.auth.login(email, password).subscribe({
      next: () => this.busy.set(false),
      error: (err) => {
        this.busy.set(false);
        if (problemOf(err)?.code === 'EMAIL_NOT_VERIFIED') {
          this.unverified.set(true);
          return;
        }
        if (applyServerErrors(this.form, err)) return;
        this.error.set(authErrorMessage(err));
      },
    });
  }

  /** Étape « code » : POST /api/auth/otp/verify (ou code de secours) ; succès → la page demandée. */
  protected verify(code: OtpCodeRequest): void {
    this.error.set(null);
    this.busy.set(true);
    this.auth.verifyOtp(code).subscribe({
      next: () => this.busy.set(false),
      error: (err) => {
        this.busy.set(false);
        this.codeForm()?.clear();
        this.error.set(this.otpErrorMessage(err));
      },
    });
  }

  /** Verrouillage : l'heure de déblocage, et le recours à un autre administrateur. */
  private otpErrorMessage(err: unknown): string {
    const retryAfter = toApiError(err).retryAfter;
    if (hasCode(err, 'OTP_LOCKED') && retryAfter) {
      return `Trop de codes erronés : saisie bloquée jusqu’à ${unlockTime(retryAfter)}. Un autre administrateur peut vous débloquer.`;
    }
    return authErrorMessage(err);
  }

  protected cancelMfa(): void {
    this.error.set(null);
    this.auth.logout().subscribe();
  }

  protected resendEmail(): void {
    this.resendState.set('busy');
    this.auth.resendVerification(this.form.controls.email.value).subscribe({
      next: () => this.resendState.set('sent'),
      error: (err) => {
        this.resendState.set('idle');
        this.error.set(authErrorMessage(err));
      },
    });
  }
}
