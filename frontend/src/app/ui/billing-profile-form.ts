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
  notEmptyValidator,
  siretValidator,
  sirenValidator,
  vatValidator,
} from '../auth/validators';
import { EaAlert } from './alert';
import { EaField } from './field';
import { EaFocusFirstError } from './focus-first-error';

/**
 * Le formulaire de l'identité de facturation (raison sociale, adresse, SIREN, SIRET, TVA), écrit par
 * PUT /api/account/billing et relu tel que le serveur le normalise. Partagé par /compte/profil et le parcours
 * d'achat (SPEC-10-espace-client.md §3.4 : le profil manquant se remplit dans le flux).
 */
@Component({
  selector: 'ea-billing-profile-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaFocusFirstError, ReactiveFormsModule, EaField, EaAlert],
  template: `
    <form eaFocusFirstError class="form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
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

      <fieldset class="field-group">
        <legend>Adresse de facturation</legend>
        <ea-field
          label="Numéro et voie"
          id="line1"
          [control]="form.controls.address.controls.line1"
          autocomplete="address-line1"
          placeholder="18 rue de la Loi"
        />
        <ea-field
          label="Complément (facultatif)"
          id="line2"
          [control]="form.controls.address.controls.line2"
          autocomplete="address-line2"
          placeholder="Bâtiment, étage, BP…"
        />
        <div class="field-row">
          <ea-field
            label="Code postal"
            id="postalCode"
            [control]="form.controls.address.controls.postalCode"
            autocomplete="postal-code"
            placeholder="75007"
          />
          <ea-field
            label="Ville"
            id="city"
            [control]="form.controls.address.controls.city"
            autocomplete="address-level2"
            placeholder="Paris"
          />
        </div>
      </fieldset>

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
    // les champs de l'adresse tels que Stripe et Factur-X les prennent (France)
    address: new FormGroup({
      line1: new FormControl('', { nonNullable: true, validators: [notEmptyValidator] }),
      line2: new FormControl('', { nonNullable: true }),
      postalCode: new FormControl('', { nonNullable: true, validators: [notEmptyValidator] }),
      city: new FormControl('', { nonNullable: true, validators: [notEmptyValidator] }),
    }),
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
        address: {
          line1: typed.address.line1,
          line2: typed.address.line2.trim() ? typed.address.line2 : null,
          postalCode: typed.address.postalCode,
          city: typed.address.city,
          country: 'FR',
        },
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
      address: {
        line1: billing.address.line1,
        line2: billing.address.line2 ?? '',
        postalCode: billing.address.postalCode,
        city: billing.address.city,
      },
      siren: billing.siren,
      siret: billing.siret ?? '',
      vatNumber: billing.vatNumber ?? '',
    });
    this.form.markAsPristine();
  }
}
