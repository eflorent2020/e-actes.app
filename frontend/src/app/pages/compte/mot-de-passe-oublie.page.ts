import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../ui/alert';
import { AuthShell } from '../../ui/auth-shell';
import { EaField } from '../../ui/field';
import { EaIcon } from '../../ui/icon';
import { AuthService } from '../../auth/auth.service';
import { applyServerErrors, authErrorMessage } from '../../auth/auth-errors';
import { emailValidator } from '../../auth/validators';
import { ROUTES } from '../../routes';
import { EaFocusFirstError } from '../../ui/focus-first-error';

export const routeMeta: RouteMeta = {
  title: 'Mot de passe oublié · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Recevez un lien pour choisir un nouveau mot de passe alex-app.fr.',
    },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/**
 * POST /api/auth/password/forgot (202 quelle que soit l'adresse). Le lien email pointe vers
 * /compte/nouveau-mot-de-passe?token=… et reste valable 1 h, à usage unique.
 */
@Component({
  selector: 'ea-mot-de-passe-oublie',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EaFocusFirstError,
    ReactiveFormsModule,
    RouterLink,
    AuthShell,
    EaField,
    EaAlert,
    EaIcon,
  ],
  template: `
    <ea-auth-shell eyebrow="Votre compte">
      <span heading>
        @if (sent()) {
          Vérifiez votre boîte mail
        } @else {
          Mot de passe oublié
        }
      </span>
      <span lede>
        @if (sent()) {
          Si <strong>{{ sentEmail() }}</strong> correspond à un compte, un lien vient de partir.
        } @else {
          Indiquez votre adresse : nous vous envoyons un lien pour en choisir un nouveau.
        }
      </span>

      @if (sent()) {
        <div class="sent">
          <span class="sent__icon"><ea-icon name="mail" [size]="26" /></span>
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          <p>
            Le lien est valable <strong>1 heure</strong> et ne sert qu’une fois. Il ouvre une page
            pour choisir votre nouveau mot de passe.
          </p>
          <p class="xs mute-3">
            Rien reçu ? Regardez dans les indésirables, ou vérifiez l’adresse saisie.
          </p>
          @if (resendState() === 'sent') {
            <ea-alert kind="ok">Email renvoyé. Il peut prendre une minute.</ea-alert>
          } @else {
            <button
              type="button"
              class="btn btn--secondary btn--block"
              (click)="resendEmail()"
              [disabled]="resendState() === 'busy'"
            >
              <ea-icon name="refresh" [size]="16" />
              {{ resendState() === 'busy' ? 'Envoi…' : 'Renvoyer l’email' }}
            </button>
          }
          <button type="button" class="btn btn--link" (click)="editAddress()">
            <ea-icon name="arrow-left" [size]="15" /> Modifier l’adresse
          </button>
        </div>
      } @else {
        <form eaFocusFirstError class="form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          <ea-field
            label="Adresse email"
            id="email"
            type="email"
            [control]="form.controls.email"
            autocomplete="username"
            placeholder="vous@cabinet.fr"
          />
          <button
            class="btn btn--primary btn--block btn--lg"
            type="submit"
            [class.is-loading]="busy()"
            [disabled]="busy()"
          >
            Recevoir le lien
            <ea-icon name="arrow-right" [size]="16" />
          </button>
        </form>
      }

      <span foot>Vous vous en souvenez ? <a [routerLink]="ROUTES.connexion">Se connecter</a></span>
    </ea-auth-shell>
  `,
})
export default class MotDePasseOubliePage {
  protected readonly ROUTES = ROUTES;

  protected readonly form = new FormGroup({
    email: new FormControl('', { nonNullable: true, validators: [emailValidator] }),
  });

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly sent = signal(false);
  protected readonly sentEmail = signal('');
  protected readonly resendState = signal<'idle' | 'busy' | 'sent'>('idle');

  private readonly auth = inject(AuthService);

  protected submit(): void {
    this.error.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const email = this.form.controls.email.value;
    this.auth.forgotPassword(email).subscribe({
      next: () => {
        this.sentEmail.set(email);
        this.sent.set(true);
        this.busy.set(false);
      },
      error: (err) => {
        this.busy.set(false);
        if (applyServerErrors(this.form, err)) return;
        this.error.set(authErrorMessage(err));
      },
    });
  }

  protected resendEmail(): void {
    this.resendState.set('busy');
    this.auth.forgotPassword(this.sentEmail()).subscribe({
      next: () => this.resendState.set('sent'),
      error: (err) => {
        this.resendState.set('idle');
        this.error.set(authErrorMessage(err));
      },
    });
  }

  protected editAddress(): void {
    this.sent.set(false);
    this.resendState.set('idle');
    this.error.set(null);
  }
}
