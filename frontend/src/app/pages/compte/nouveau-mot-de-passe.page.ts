import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../ui/alert';
import { AuthShell } from '../../ui/auth-shell';
import { EaField } from '../../ui/field';
import { EaIcon } from '../../ui/icon';
import { AuthService } from '../../auth/auth.service';
import { applyServerErrors, authErrorMessage, problemOf } from '../../auth/auth-errors';
import { isToken, matchValidator, passwordPolicyValidator } from '../../auth/validators';
import { ROUTES } from '../../routes';
import { EaFocusFirstError } from '../../ui/focus-first-error';

export const routeMeta: RouteMeta = {
  title: 'Nouveau mot de passe · alex-app.fr',
  meta: [
    { name: 'description', content: 'Choisissez un nouveau mot de passe alex-app.fr.' },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/**
 * La page du lien email « mot de passe oublié » (?token=…). POST /api/auth/password/reset
 * uniquement au clic : les scanners de messagerie prefetchent les liens, un GET ne consomme rien.
 * Le succès (204) ferme toutes les sessions ; l'utilisateur se reconnecte.
 */
@Component({
  selector: 'ea-nouveau-mot-de-passe',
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
      <span heading>Nouveau mot de passe</span>
      <span lede>Choisissez un mot de passe que vous n’utilisez nulle part ailleurs.</span>

      @if (!tokenOk() || invalidLink()) {
        <div class="sent">
          <span class="sent__icon sent__icon--warn"><ea-icon name="alert" [size]="26" /></span>
          <p>
            Ce lien n’est pas valide. Il a peut-être expiré — il vaut <strong>1 heure</strong> — ou
            a déjà servi. Demandez-en un nouveau.
          </p>
          <a class="btn btn--primary btn--block" [routerLink]="ROUTES.motDePasseOublie">
            Demander un nouveau lien
            <ea-icon name="arrow-right" [size]="16" />
          </a>
        </div>
      } @else if (done()) {
        <div class="sent">
          <span class="sent__icon sent__icon--ok"><ea-icon name="check" [size]="26" /></span>
          <p>
            Votre mot de passe est modifié. Par sécurité, toutes vos sessions ont été fermées :
            reconnectez-vous avec le nouveau.
          </p>
          <a class="btn btn--primary btn--block" [routerLink]="ROUTES.connexion">
            Se connecter
            <ea-icon name="arrow-right" [size]="16" />
          </a>
        </div>
      } @else {
        <form eaFocusFirstError class="form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          <ea-field
            label="Nouveau mot de passe"
            id="new-password"
            type="password"
            [control]="form.controls.newPassword"
            autocomplete="new-password"
            [showStrength]="true"
            hint="12 caractères minimum, jusqu’à 128. Une phrase longue est idéale."
          />
          <ea-field
            label="Confirmer le mot de passe"
            id="confirm-password"
            type="password"
            [control]="form.controls.confirm"
            autocomplete="new-password"
          />
          <button
            class="btn btn--primary btn--block btn--lg"
            type="submit"
            [class.is-loading]="busy()"
            [disabled]="busy()"
          >
            Enregistrer le mot de passe
            <ea-icon name="check" [size]="16" />
          </button>
        </form>
      }

      <span foot
        >Besoin d’un autre lien ?
        <a [routerLink]="ROUTES.motDePasseOublie">Mot de passe oublié</a></span
      >
    </ea-auth-shell>
  `,
})
export default class NouveauMotDePassePage {
  protected readonly ROUTES = ROUTES;

  /** Le jeton du lien email, lié depuis l'URL (?token=…) par withComponentInputBinding. */
  readonly token = input('');

  protected readonly tokenOk = computed(() => isToken(this.token()));

  protected readonly form = new FormGroup({
    // L'email du compte n'est pas connu ici : le serveur vérifiera SAME_AS_EMAIL lui-même.
    newPassword: new FormControl('', {
      nonNullable: true,
      validators: [passwordPolicyValidator(() => '')],
    }),
    confirm: new FormControl('', { nonNullable: true }),
  });

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly done = signal(false);
  protected readonly invalidLink = signal(false);

  private readonly auth = inject(AuthService);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    const { newPassword, confirm } = this.form.controls;
    confirm.setValidators([Validators.required, matchValidator(newPassword)]);
    // La confirmation se revalide à chaque frappe du nouveau mot de passe.
    newPassword.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => confirm.updateValueAndValidity());
  }

  protected submit(): void {
    this.error.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.auth.resetPassword(this.token(), this.form.controls.newPassword.value).subscribe({
      next: () => {
        this.done.set(true);
        this.busy.set(false);
      },
      error: (err) => {
        this.busy.set(false);
        if (problemOf(err)?.code === 'INVALID_TOKEN') {
          this.invalidLink.set(true);
          return;
        }
        if (applyServerErrors(this.form, err)) return;
        this.error.set(authErrorMessage(err));
      },
    });
  }
}
