import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../ui/alert';
import { AuthShell } from '../../ui/auth-shell';
import { EaField } from '../../ui/field';
import { EaIcon } from '../../ui/icon';
import { AuthService } from '../../auth/auth.service';
import { applyServerErrors, authErrorMessage, problemOf } from '../../auth/auth-errors';
import { emailValidator, loginPasswordValidator, safeReturnUrl } from '../../auth/validators';
import { ROUTES } from '../../routes';

export const routeMeta: RouteMeta = {
  title: 'Connexion · e-actes.app',
  meta: [
    { name: 'description', content: 'Connectez-vous à votre compte e-actes.app.' },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/** POST /api/auth/login ; 403 EMAIL_NOT_VERIFIED propose de renvoyer l'email de confirmation. */
@Component({
  selector: 'ea-connexion',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, AuthShell, EaField, EaAlert, EaIcon],
  template: `
    <ea-auth-shell eyebrow="Votre compte">
      <span heading>Connexion</span>
      <span lede>Heureux de vous revoir. Le cabinet vous attend.</span>

      <form class="form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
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

      <span foot
        >Pas encore de compte ? <a [routerLink]="ROUTES.inscription">Créer un compte</a></span
      >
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

  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  constructor() {
    // Déjà connecté (session active, ou connexion qui vient de réussir) : on ne reste pas ici.
    effect(() => {
      if (this.auth.account()) {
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
