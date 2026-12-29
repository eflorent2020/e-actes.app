import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import type { RouteMeta } from '@analogjs/router';

import { AccountApi } from '../../../api/account.api';
import type { SiteSession } from '../../../api/types';
import { browserLabel } from '../../../auth/user-agent';
import { EaDate } from '../../../ui/data/display';
import { EaError, EaSkeleton } from '../../../ui/states';
import { AuthService } from '../../../auth/auth.service';
import { applyServerErrors, authErrorMessage, hasCode } from '../../../auth/auth-errors';
import {
  loginPasswordValidator,
  matchValidator,
  passwordPolicyValidator,
} from '../../../auth/validators';
import { EaAlert } from '../../../ui/alert';
import { EaConfirmDialog } from '../../../ui/confirm-dialog';
import { EaField } from '../../../ui/field';
import { EaFocusFirstError } from '../../../ui/focus-first-error';

export const routeMeta: RouteMeta = {
  title: 'Sécurité · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'Changer le mot de passe de votre compte alex-app.fr, ou supprimer le compte.',
    },
  ],
};

/**
 * Sécurité du compte (SPEC-00-socle.md §2.2) : changement de mot de passe (PUT /api/account/password, qui ferme
 * les autres sessions) et demande de suppression (POST /api/account/deletion : un lien de confirmation part par
 * email, rien n'est effacé avant). Les sessions ouvertes (« se déconnecter partout ») viendront avec B8.
 */
@Component({
  selector: 'ea-compte-securite',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EaFocusFirstError,
    ReactiveFormsModule,
    EaAlert,
    EaField,
    EaConfirmDialog,
    EaDate,
    EaError,
    EaSkeleton,
  ],
  template: `
    <section class="settings-block" aria-labelledby="pwd-title">
      <h2 id="pwd-title">Mot de passe</h2>
      <form
        eaFocusFirstError
        class="form"
        [formGroup]="password"
        (ngSubmit)="changePassword()"
        novalidate
      >
        @if (pwdError(); as message) {
          <ea-alert kind="error">{{ message }}</ea-alert>
        }
        @if (pwdDone()) {
          <ea-alert kind="ok">
            Mot de passe changé. Vos autres sessions et appareils ont été déconnectés ; un email
            vous le confirme.
          </ea-alert>
        }
        <ea-field
          label="Mot de passe actuel"
          id="current-password"
          type="password"
          [control]="password.controls.current"
          autocomplete="current-password"
        />
        <ea-field
          label="Nouveau mot de passe"
          id="new-password"
          type="password"
          [control]="password.controls.newPassword"
          autocomplete="new-password"
          [showStrength]="true"
          hint="12 caractères minimum, jusqu’à 128. Une phrase longue est idéale."
        />
        <ea-field
          label="Confirmer le nouveau mot de passe"
          id="confirm-password"
          type="password"
          [control]="password.controls.confirm"
          autocomplete="new-password"
        />
        <div>
          <button class="btn btn--primary" type="submit" [disabled]="pwdBusy()">
            {{ pwdBusy() ? 'Enregistrement…' : 'Changer le mot de passe' }}
          </button>
        </div>
      </form>
    </section>

    <section class="settings-block" aria-labelledby="sessions-title">
      <h2 id="sessions-title">Sessions ouvertes</h2>
      <p class="field__hint">
        Les navigateurs connectés à votre compte. Les applications de bureau se gèrent dans
        Appareils.
      </p>
      @if (sessionsDone(); as message) {
        <ea-alert kind="ok">{{ message }}</ea-alert>
      }
      @if (sessions() === null) {
        <ea-skeleton [lines]="2" label="Chargement des sessions…" />
      } @else if (sessionsFailed()) {
        <ea-error message="Les sessions n’ont pas pu être chargées." (retry)="loadSessions()" />
      } @else {
        <ul class="docs" role="list">
          @for (s of sessions(); track s.id) {
            <li>
              <span class="docs__name">{{ label(s.userAgent) }}</span>
              <span class="docs__meta">
                @if (s.current) {
                  <strong>cette session</strong> ·
                }
                ouverte le <ea-date [value]="s.createdAt" mode="short" />, active
                <ea-date [value]="s.lastSeenAt" />
              </span>
              @if (!s.current) {
                <button type="button" class="btn btn--ghost btn--sm" (click)="end(s)">
                  Se déconnecter
                </button>
              }
            </li>
          }
        </ul>
        @if (others() > 0) {
          <div>
            <button type="button" class="btn btn--secondary" (click)="confirmEndAll.set(true)">
              Se déconnecter partout ailleurs
            </button>
          </div>
        }
      }
    </section>

    <section class="settings-block" aria-labelledby="delete-title">
      <h2 id="delete-title">Supprimer le compte</h2>
      @if (deletionSent()) {
        <ea-alert kind="ok">
          <p>
            Un email de confirmation vient de partir vers {{ auth.account()?.email }}. Le compte
            n’est supprimé qu’au clic sur son lien, valable 30 minutes.
          </p>
        </ea-alert>
      } @else {
        <ul class="field__hint">
          <li>vos abonnements sont résiliés et vos crédits IA perdus ;</li>
          <li>la sauvegarde chiffrée est effacée immédiatement ;</li>
          <li>les applications de bureau sont déconnectées ;</li>
          <li>
            les factures déjà émises sont conservées 10 ans au nom de l’acheteur (obligation
            légale).
          </li>
        </ul>
        <p class="field__hint">Vos fichiers restent sur vos postes.</p>
        <form
          eaFocusFirstError
          class="form"
          [formGroup]="deletion"
          (ngSubmit)="askDeletion()"
          novalidate
        >
          @if (delError(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          <ea-field
            label="Votre mot de passe"
            id="delete-password"
            type="password"
            [control]="deletion.controls.password"
            autocomplete="current-password"
          />
          <div>
            <button class="btn btn--secondary" type="submit">Supprimer mon compte…</button>
          </div>
        </form>
      }
    </section>

    <ea-confirm-dialog
      title="Se déconnecter partout ailleurs ?"
      confirmLabel="Fermer les autres sessions"
      [danger]="false"
      [open]="confirmEndAll()"
      [busy]="sessionsBusy()"
      (confirmed)="endAll()"
      (cancelled)="confirmEndAll.set(false)"
    >
      <p>
        Les {{ others() }} autres sessions seront fermées ; celle-ci reste ouverte. Changez votre
        mot de passe si vous ne reconnaissez pas une session.
      </p>
    </ea-confirm-dialog>

    <ea-confirm-dialog
      title="Supprimer votre compte ?"
      confirmLabel="Envoyer le lien de suppression"
      typeToConfirm="supprimer"
      [open]="confirming()"
      [busy]="delBusy()"
      (confirmed)="sendDeletion()"
      (cancelled)="confirming.set(false)"
    >
      <p>
        Un email de confirmation sera envoyé à <strong>{{ auth.account()?.email }}</strong>. La
        suppression, définitive, n’aura lieu qu’au clic sur son lien.
      </p>
    </ea-confirm-dialog>
  `,
})
export default class SecuritePage {
  protected readonly auth = inject(AuthService);
  private readonly account = inject(AccountApi);

  protected readonly password = new FormGroup({
    current: new FormControl('', { nonNullable: true, validators: [loginPasswordValidator] }),
    newPassword: new FormControl('', {
      nonNullable: true,
      validators: [passwordPolicyValidator((): string => this.auth.account()?.email ?? '')],
    }),
    confirm: new FormControl('', { nonNullable: true }),
  });
  protected readonly pwdBusy = signal(false);
  protected readonly pwdError = signal<string | null>(null);
  protected readonly pwdDone = signal(false);

  protected readonly deletion = new FormGroup({
    password: new FormControl('', { nonNullable: true, validators: [loginPasswordValidator] }),
  });
  protected readonly confirming = signal(false);
  protected readonly delBusy = signal(false);
  protected readonly delError = signal<string | null>(null);
  protected readonly deletionSent = signal(false);

  protected readonly sessions = signal<SiteSession[] | null>(null);
  protected readonly sessionsFailed = signal(false);
  protected readonly sessionsBusy = signal(false);
  protected readonly sessionsDone = signal<string | null>(null);
  protected readonly confirmEndAll = signal(false);
  protected readonly others = computed(
    () => (this.sessions() ?? []).filter((s) => !s.current).length,
  );
  protected readonly label = browserLabel;

  constructor() {
    this.loadSessions();
    const { newPassword, confirm } = this.password.controls;
    confirm.setValidators([Validators.required, matchValidator(newPassword)]);
    newPassword.valueChanges
      .pipe(takeUntilDestroyed(inject(DestroyRef)))
      .subscribe(() => confirm.updateValueAndValidity());
  }

  protected changePassword(): void {
    this.pwdError.set(null);
    this.pwdDone.set(false);
    if (this.password.invalid) {
      this.password.markAllAsTouched();
      return;
    }
    this.pwdBusy.set(true);
    const { current, newPassword } = this.password.getRawValue();
    this.account.changePassword(current, newPassword).subscribe({
      next: () => {
        this.pwdBusy.set(false);
        this.pwdDone.set(true);
        this.password.reset();
      },
      error: (err) => {
        this.pwdBusy.set(false);
        if (hasCode(err, 'WRONG_PASSWORD')) {
          this.password.controls.current.setErrors({
            server: 'Le mot de passe actuel est incorrect.',
          });
          return;
        }
        if (!applyServerErrors(this.password, err)) this.pwdError.set(authErrorMessage(err));
      },
    });
  }

  protected loadSessions(): void {
    this.sessionsFailed.set(false);
    this.account.sessions().subscribe({
      next: (list) => this.sessions.set(list),
      error: () => {
        this.sessionsFailed.set(true);
        this.sessions.set([]);
      },
    });
  }

  protected end(s: SiteSession): void {
    this.sessionsDone.set(null);
    this.account.endSession(s.id).subscribe({
      next: () => {
        this.sessionsDone.set(`Session « ${browserLabel(s.userAgent)} » fermée.`);
        this.loadSessions();
      },
      error: () => this.loadSessions(),
    });
  }

  protected endAll(): void {
    this.sessionsBusy.set(true);
    this.account.endOtherSessions().subscribe({
      next: () => {
        this.sessionsBusy.set(false);
        this.confirmEndAll.set(false);
        this.sessionsDone.set('Toutes les autres sessions sont fermées.');
        this.loadSessions();
      },
      error: () => {
        this.sessionsBusy.set(false);
        this.confirmEndAll.set(false);
        this.loadSessions();
      },
    });
  }

  protected askDeletion(): void {
    this.delError.set(null);
    if (this.deletion.invalid) {
      this.deletion.markAllAsTouched();
      return;
    }
    this.confirming.set(true);
  }

  protected sendDeletion(): void {
    this.delBusy.set(true);
    this.account.requestDeletion(this.deletion.controls.password.value).subscribe({
      next: () => {
        this.delBusy.set(false);
        this.confirming.set(false);
        this.deletionSent.set(true);
      },
      error: (err) => {
        this.delBusy.set(false);
        this.confirming.set(false);
        if (hasCode(err, 'WRONG_PASSWORD')) {
          this.deletion.controls.password.setErrors({ server: 'Le mot de passe est incorrect.' });
        } else {
          this.delError.set(authErrorMessage(err));
        }
      },
    });
  }
}
