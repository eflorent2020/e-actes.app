import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';

import type { BillingProfile } from '../auth/api';
import { applyServerErrors, authErrorMessage } from '../auth/auth-errors';
import { AuthService } from '../auth/auth.service';
import {
  fieldErrorText,
  notEmptyValidator,
  siretValidator,
  sirenValidator,
  vatValidator,
} from '../auth/validators';
import { EaAlert } from './alert';
import { EaField } from './field';
import { EaIcon } from './icon';

/**
 * Le formulaire de l'identité de facturation (raison sociale, adresse, SIREN, SIRET, TVA), écrit par
 * PUT /api/account/billing et relu tel que le serveur le normalise. Partagé par /compte/profil et le parcours
 * d'achat (SPEC-10-espace-client.md §3.4 : le profil manquant se remplit dans le flux).
 */
@Component({
  selector: 'ea-billing-profile-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, EaField, EaAlert, EaIcon],
  template: `
    <form class="form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
      @if (error(); as message) {
        <ea-alert kind="error">{{ message }}</ea-alert>
      }

      <ea-field
        label="Raison sociale"
        id="company"
        [control]="form.controls.company"
        autocomplete="organization"
        placeholder="Nom du cabinet"
        hint="Sur une seule ligne, telle qu’elle s’imprime en tête de facture."
      />

      <div class="field">
        <div class="field__label">
          <label for="address">Adresse de facturation</label>
        </div>
        <textarea
          class="input"
          id="address"
          rows="3"
          maxlength="500"
          autocomplete="street-address"
          placeholder="Numéro et rue&#10;Code postal et ville"
          [formControl]="form.controls.address"
          [attr.aria-invalid]="addressError() !== null"
          aria-describedby="address-hint"
        ></textarea>
        @if (addressError(); as message) {
          <p class="field__error" id="address-error">
            <ea-icon name="alert" [size]="14" /> {{ message }}
          </p>
        } @else {
          <p class="field__hint" id="address-hint">
            Une ligne par étage de l’adresse, comme sur vos courriers.
          </p>
        }
      </div>

      <ea-field
        label="SIREN"
        id="siren"
        [control]="form.controls.siren"
        autocomplete="off"
        placeholder="9 chiffres"
        hint="Les espaces sont acceptés : ils sont retirés à l’enregistrement."
      />
      <ea-field
        label="SIRET (facultatif)"
        id="siret"
        [control]="form.controls.siret"
        autocomplete="off"
        placeholder="14 chiffres"
        hint="Commence par le SIREN ci-dessus."
      />
      <ea-field
        label="N° de TVA intracommunautaire (facultatif)"
        id="vatNumber"
        [control]="form.controls.vatNumber"
        autocomplete="off"
        placeholder="FR + 11 caractères"
        hint="Forme française : FR, 2 chiffres, puis les 9 chiffres du SIREN."
      />

      <button class="btn btn--primary" type="submit" [disabled]="busy()">
        {{ busy() ? 'Enregistrement…' : submitLabel() }}
      </button>
    </form>
  `,
})
export class EaBillingProfileForm {
  readonly submitLabel = input('Enregistrer');
  /** Le profil enregistré, normalisé par le serveur. */
  readonly saved = output<BillingProfile>();
  private readonly auth = inject(AuthService);

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = new FormGroup({
    company: new FormControl('', { nonNullable: true, validators: [notEmptyValidator] }),
    address: new FormControl('', { nonNullable: true, validators: [notEmptyValidator] }),
    siren: new FormControl('', { nonNullable: true, validators: [sirenValidator] }),
    siret: new FormControl('', {
      nonNullable: true,
      validators: [siretValidator((): string => this.form.controls.siren.value)],
    }),
    vatNumber: new FormControl('', { nonNullable: true, validators: [vatValidator] }),
  });

  constructor() {
    // Le serveur normalise les numéros : le formulaire affiche sa réponse, pas ce qui a été tapé.
    effect(() => this.fill(this.auth.account()?.billing));
  }

  protected addressError(): string | null {
    const control = this.form.controls.address;
    return control.invalid && (control.touched || control.dirty) ? fieldErrorText(control) : null;
  }

  protected submit(): void {
    this.error.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const typed = this.form.getRawValue();
    this.busy.set(true);
    this.auth
      .saveBilling({
        company: typed.company,
        address: typed.address,
        siren: typed.siren,
        siret: typed.siret.trim() ? typed.siret : null,
        vatNumber: typed.vatNumber.trim() ? typed.vatNumber : null,
      })
      .subscribe({
        next: (billing) => {
          this.busy.set(false);
          this.saved.emit(billing);
        },
        error: (err) => {
          this.busy.set(false);
          if (!applyServerErrors(this.form, err)) this.error.set(authErrorMessage(err));
        },
      });
  }

  private fill(billing: BillingProfile | null | undefined): void {
    if (!billing) return;
    this.form.patchValue({
      company: billing.company,
      address: billing.address,
      siren: billing.siren,
      siret: billing.siret ?? '',
      vatNumber: billing.vatNumber ?? '',
    });
    this.form.markAsPristine();
  }
}
