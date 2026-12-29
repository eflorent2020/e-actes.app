import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../ui/alert';
import { AuthShell } from '../../ui/auth-shell';
import { EaField } from '../../ui/field';
import { EaIcon } from '../../ui/icon';
import { AuthService } from '../../auth/auth.service';
import { applyServerErrors, authErrorMessage } from '../../auth/auth-errors';
import { emailValidator, passwordPolicyValidator } from '../../auth/validators';
import { ROUTES } from '../../routes';
import { EaFocusFirstError } from '../../ui/focus-first-error';

export const routeMeta: RouteMeta = {
  title: 'Créer un compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Créez votre compte alex-app.fr : confirmation par email, mot de passe libre.',
    },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/**
 * POST /api/auth/register (202). Anti-énumération : la réponse ne dit jamais si l'adresse a déjà
 * un compte — le panneau « vérifiez votre boîte mail » est donc le même dans tous les cas.
 */
@Component({
  selector: 'ea-inscription',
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
          Créer votre compte
        }
      </span>
      <span lede>
        @if (sent()) {
          Un lien de confirmation vient d’être envoyé à <strong>{{ sentEmail() }}</strong>.
        } @else {
          Un seul compte pour l’app de bureau et les services Alex.
        }
      </span>

      @if (sent()) {
        <div class="sent">
          <span class="sent__icon"><ea-icon name="mail" [size]="26" /></span>
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          <p>
            Le lien est valable <strong>48 h</strong>. Cliquez dessus pour activer votre compte :
            vous serez connecté aussitôt.
          </p>
          <p class="xs mute-3">Vous ne le trouvez pas ? Regardez dans les indésirables.</p>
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
            autocomplete="email"
            placeholder="vous@cabinet.fr"
            hint="Celle du cabinet, de préférence : elle servira à vous connecter."
          />
          <ea-field
            label="Mot de passe"
            id="password"
            type="password"
            [control]="form.controls.password"
            autocomplete="new-password"
            [showStrength]="true"
            hint="12 caractères minimum. Une phrase longue vaut mieux qu’un mot compliqué."
          />

          <div class="field">
            <label class="check">
              <input type="checkbox" formControlName="acceptTerms" />
              <span
                >J’accepte les
                <a [routerLink]="ROUTES.conditionsGenerales" target="_blank"
                  >conditions générales d’utilisation et de vente</a
                >
                et la
                <a [routerLink]="ROUTES.confidentialite">politique de confidentialité</a>.</span
              >
            </label>
            @if (termsError(); as message) {
              <p class="field__error"><ea-icon name="alert" [size]="14" /> {{ message }}</p>
            }
          </div>

          <button
            class="btn btn--primary btn--block btn--lg"
            type="submit"
            [class.is-loading]="busy()"
            [disabled]="busy()"
          >
            Créer mon compte
            <ea-icon name="arrow-right" [size]="16" />
          </button>
        </form>
      }

      <span foot>Déjà un compte ? <a [routerLink]="ROUTES.connexion">Se connecter</a></span>
    </ea-auth-shell>
  `,
})
export default class InscriptionPage {
  protected readonly ROUTES = ROUTES;

  // Les contrôles d'abord : le validateur du mot de passe lit l'email, pas le groupe (pas de
  // référence circulaire dans l'initialiseur, TS7022).
  private readonly email = new FormControl('', { nonNullable: true, validators: [emailValidator] });
  private readonly password = new FormControl('', {
    nonNullable: true,
    validators: [passwordPolicyValidator(() => this.email.value)],
  });
  private readonly acceptTerms = new FormControl(false, {
    nonNullable: true,
    validators: [Validators.requiredTrue],
  });
  protected readonly form = new FormGroup({
    email: this.email,
    password: this.password,
    acceptTerms: this.acceptTerms,
  });

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly sent = signal(false);
  protected readonly sentEmail = signal('');
  protected readonly resendState = signal<'idle' | 'busy' | 'sent'>('idle');
  protected readonly termsError = signal<string | null>(null);

  private readonly auth = inject(AuthService);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    // Zoneless : l'état de la case à cocher est miroité dans un signal pour le template.
    const terms = this.acceptTerms;
    const sync = () => {
      const show = terms.invalid && (terms.touched || terms.dirty);
      const server = terms.errors?.['server'];
      this.termsError.set(
        show
          ? typeof server === 'string'
            ? server
            : 'Vous devez accepter les conditions pour créer un compte.'
          : null,
      );
    };
    terms.events.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(sync);
    // Le mot de passe ne doit pas être l'email : revalider quand l'email change.
    this.email.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.password.updateValueAndValidity());
  }

  protected submit(): void {
    this.error.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const { email, password } = this.form.getRawValue();
    this.auth.register(email, password, true).subscribe({
      next: () => {
        this.sentEmail.set(email);
        this.sent.set(true);
        this.busy.set(false);
        this.password.reset();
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
    this.auth.resendVerification(this.sentEmail()).subscribe({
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
