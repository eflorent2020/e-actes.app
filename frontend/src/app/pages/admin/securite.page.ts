import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import type { RouteMeta } from '@analogjs/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { encode } from 'uqr';

import { OtpApi, type OtpEnrollment } from '../../api/otp.api';
import { AuthService } from '../../auth/auth.service';
import { authErrorMessage, hasCode } from '../../auth/auth-errors';
import { qrPath, recoveryCodesFile, totpDigits } from '../../auth/otp-code';
import { loginPasswordValidator, textStamp } from '../../auth/validators';
import { AdminSession } from '../../state/admin-session';
import { StepUp } from '../../state/step-up';
import { EaAlert } from '../../ui/alert';
import { EaField } from '../../ui/field';
import { EaIcon } from '../../ui/icon';
import { EaSecretOnce } from '../../ui/secret-once';
import { EaFocusFirstError } from '../../ui/focus-first-error';

export const routeMeta: RouteMeta = {
  title: 'Mon second facteur · Administration · alex-app.fr',
};

type Step = 'idle' | 'password' | 'scan' | 'codes';

/**
 * Le second facteur de l'administrateur (CONCEPTION-admin-otp.md §A2, §A3) : inscription (mot de passe → QR code
 * et secret → premier code → 10 codes de secours affichés une fois), état, nouveaux codes de secours, changement
 * d'application. Le secret et les codes ne vivent que le temps de l'écran.
 */
@Component({
  selector: 'ea-admin-securite',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaFocusFirstError, ReactiveFormsModule, EaAlert, EaField, EaIcon, EaSecretOnce],
  template: `
    <h1 class="admin__title">Mon second facteur</h1>
    <p class="field__hint">
      Un code à 6 chiffres, produit par une application d’authentification (Aegis, Google ou
      Microsoft Authenticator, 1Password, Bitwarden…), protège l’administration. Pas de SMS ni de
      code par email.
    </p>

    @if (error(); as message) {
      <ea-alert kind="error">{{ message }}</ea-alert>
    }

    @switch (step()) {
      @case ('password') {
        <section class="settings-block" aria-labelledby="enroll-title">
          <h2 id="enroll-title">
            {{
              status()?.enrolled ? 'Changer d’application' : 'Activer la double authentification'
            }}
          </h2>
          <form
            eaFocusFirstError
            class="form"
            [formGroup]="passwordForm"
            (ngSubmit)="enroll()"
            novalidate
          >
            <ea-field
              label="Votre mot de passe"
              id="otp-password"
              type="password"
              [control]="passwordForm.controls.password"
              autocomplete="current-password"
              hint="Redemandé avant d’afficher le secret."
            />
            <div class="secret-once__actions">
              <button class="btn btn--primary" type="submit" [disabled]="busy()">Continuer</button>
              <button class="btn btn--ghost" type="button" (click)="step.set('idle')">
                Annuler
              </button>
            </div>
          </form>
        </section>
      }
      @case ('scan') {
        @if (enrollment(); as e) {
          <section class="settings-block" aria-labelledby="scan-title">
            <h2 id="scan-title">Scannez ce QR code avec l’application</h2>
            <div class="otp-scan">
              <svg
                class="otp-scan__qr"
                [attr.viewBox]="'0 0 ' + qr().size + ' ' + qr().size"
                role="img"
                aria-label="QR code de configuration de l’application d’authentification"
                shape-rendering="crispEdges"
              >
                <rect [attr.width]="qr().size" [attr.height]="qr().size" fill="#fff" />
                <path [attr.d]="qr().path" fill="#000" />
              </svg>
              <div class="form">
                <p class="field__hint">
                  Impossible de scanner ? Saisissez ce secret dans l’application (type « basé sur le
                  temps ») :
                </p>
                <pre class="secret-once__value">{{ e.secretBase32 }}</pre>
                <p class="field__hint">
                  Ce secret expire le {{ stamp(e.expiresAt) }} s’il n’est pas confirmé.
                </p>
                <form eaFocusFirstError class="form" (submit)="confirm($event)" novalidate>
                  <label class="field">
                    <span class="field__label">Code affiché par l’application</span>
                    <input
                      class="input input--code"
                      inputmode="numeric"
                      autocomplete="one-time-code"
                      maxlength="9"
                      placeholder="123 456"
                      [value]="code()"
                      (input)="code.set($any($event.target).value)"
                    />
                  </label>
                  <div class="secret-once__actions">
                    <button class="btn btn--primary" type="submit" [disabled]="busy() || !codeOk()">
                      Activer
                    </button>
                    <button class="btn btn--ghost" type="button" (click)="cancel()">Annuler</button>
                  </div>
                </form>
              </div>
            </div>
          </section>
        }
      }
      @case ('codes') {
        <section class="settings-block" aria-labelledby="codes-title">
          <h2 id="codes-title">Vos codes de secours</h2>
          <p class="field__hint">
            Sans votre téléphone, chaque code permet une connexion, une seule fois. Rangez-les hors
            de cet ordinateur : coffre de mots de passe, ou papier.
          </p>
          <ea-secret-once
            title="Codes de secours"
            [lines]="codes()"
            [fileText]="codesFile()"
            fileName="alex-app-codes-de-secours.txt"
            (done)="finish()"
          />
        </section>
      }
      @default {
        @if (status(); as s) {
          @if (s.enrolled) {
            <section class="settings-block" aria-labelledby="state-title">
              <h2 id="state-title">
                <ea-icon name="shield" [size]="18" /> Double authentification active
              </h2>
              <p class="account-page__meta">
                @if (s.verificationValidUntil) {
                  <span>Session vérifiée jusqu’au {{ stamp(s.verificationValidUntil) }}</span>
                }
                <span>{{ s.recoveryCodesRemaining }} code(s) de secours restant(s)</span>
              </p>
              @if (s.recoveryCodesRemaining <= 2) {
                <ea-alert kind="info"
                  >Il vous reste peu de codes de secours : générez-en de nouveaux.</ea-alert
                >
              }
              <div class="secret-once__actions">
                <button
                  class="btn btn--secondary"
                  type="button"
                  (click)="regenerate()"
                  [disabled]="busy()"
                >
                  <ea-icon name="lock" [size]="14" /> Nouveaux codes de secours
                </button>
                <button class="btn btn--secondary" type="button" (click)="start()">
                  <ea-icon name="lock" [size]="14" /> Changer d’application
                </button>
              </div>
              <p class="field__hint">
                <ea-icon name="lock" [size]="12" /> Code requis : ces actions redemandent un code de
                l’application. Les anciens codes de secours cessent de fonctionner.
              </p>
            </section>
          } @else {
            <section class="settings-block" aria-labelledby="none-title">
              <h2 id="none-title">Activez la double authentification</h2>
              <p>
                L’administration reste fermée tant que votre compte n’a pas de second facteur. Votre
                espace client, lui, fonctionne normalement.
              </p>
              @if (s.pendingEnrollment) {
                <p class="field__hint">
                  Une activation commencée n’a pas été confirmée : recommencez.
                </p>
              }
              <div>
                <button class="btn btn--primary" type="button" (click)="start()">Commencer</button>
              </div>
            </section>
          }
        }
      }
    }
  `,
})
export default class AdminSecuritePage {
  private readonly otp = inject(OtpApi);
  private readonly session = inject(AdminSession);
  private readonly auth = inject(AuthService);
  private readonly stepUp = inject(StepUp);

  protected readonly status = this.session.status;
  protected readonly step = signal<Step>('idle');
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly enrollment = signal<OtpEnrollment | null>(null);
  protected readonly code = signal('');
  protected readonly codeOk = computed(() => totpDigits(this.code()) !== null);
  protected readonly codes = signal<string[]>([]);
  protected readonly stamp = textStamp;

  protected readonly passwordForm = new FormGroup({
    password: new FormControl('', { nonNullable: true, validators: [loginPasswordValidator] }),
  });

  protected readonly qr = computed(() => {
    const uri = this.enrollment()?.otpauthUri;
    if (!uri) return { size: 0, path: '' };
    const result = encode(uri, { border: 2, ecc: 'M' });
    return { size: result.size, path: qrPath(result.data) };
  });

  protected readonly codesFile = computed(() =>
    recoveryCodesFile(this.codes(), this.auth.account()?.email ?? '', new Date()),
  );

  protected start(): void {
    this.error.set(null);
    this.passwordForm.reset();
    this.step.set('password');
  }

  protected enroll(): void {
    this.error.set(null);
    if (this.passwordForm.invalid) {
      this.passwordForm.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const password = this.passwordForm.controls.password.value;
    // Remplacer un facteur actif exige une re-vérification (409 OTP_ALREADY_ENROLLED sans elle) : code, puis
    // nouvelle demande.
    this.otp
      .enroll(password)
      .pipe(
        catchError((err) =>
          hasCode(err, 'OTP_ALREADY_ENROLLED')
            ? this.stepUp
                .request('Changer d’application d’authentification')
                .pipe(switchMap(() => this.otp.enroll(password)))
            : throwError(() => err),
        ),
      )
      .subscribe({
        next: (e) => {
          this.busy.set(false);
          this.passwordForm.reset();
          this.enrollment.set(e);
          this.code.set('');
          this.step.set('scan');
        },
        error: (err) => {
          this.busy.set(false);
          if (hasCode(err, 'WRONG_PASSWORD')) {
            this.passwordForm.controls.password.setErrors({
              server: 'Le mot de passe est incorrect.',
            });
          } else {
            this.error.set(authErrorMessage(err));
          }
        },
      });
  }

  protected confirm(event: Event): void {
    event.preventDefault();
    const code = totpDigits(this.code());
    if (!code || this.busy()) return;
    this.error.set(null);
    this.busy.set(true);
    this.otp.confirmEnrollment(code).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.enrollment.set(null); // le secret quitte la mémoire de l'écran
        this.codes.set(r.recoveryCodes);
        this.step.set('codes');
        this.session.load().subscribe();
      },
      error: (err) => {
        this.busy.set(false);
        this.code.set('');
        this.error.set(authErrorMessage(err));
        if (hasCode(err, 'ENROLLMENT_EXPIRED')) this.step.set('idle');
      },
    });
  }

  protected cancel(): void {
    this.enrollment.set(null);
    this.step.set('idle');
    this.otp.cancelEnrollment().subscribe({ next: () => this.session.load().subscribe() });
  }

  protected regenerate(): void {
    this.error.set(null);
    this.busy.set(true);
    this.otp.regenerateRecoveryCodes().subscribe({
      next: (r) => {
        this.busy.set(false);
        this.codes.set(r.recoveryCodes);
        this.step.set('codes');
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(authErrorMessage(err));
      },
    });
  }

  protected finish(): void {
    this.codes.set([]);
    this.step.set('idle');
    this.session.load().subscribe();
  }
}
