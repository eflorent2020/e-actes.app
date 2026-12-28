import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../../ui/alert';
import { EaField } from '../../../ui/field';
import { EaIcon } from '../../../ui/icon';
import { AuthService } from '../../../auth/auth.service';
import type { BillingProfile } from '../../../auth/api';
import { applyServerErrors, authErrorMessage } from '../../../auth/auth-errors';
import {
  fieldErrorText,
  notEmptyValidator,
  safeReturnUrl,
  siretValidator,
  sirenValidator,
  textStamp,
  vatValidator,
} from '../../../auth/validators';

export const routeMeta: RouteMeta = {
  title: 'Profil · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'L’identité de facturation de votre cabinet : raison sociale, adresse, SIREN, TVA.',
    },
  ],
};

/**
 * L'identité de facturation (ex-onglet Facturation) : celle que portent les factures alex-app.fr, écrite par
 * PUT /api/account/billing, relue telle que le serveur la normalise. `?retour=` : la page à reprendre une fois
 * le profil enregistré (une souscription refusée en `BILLING_PROFILE_REQUIRED`, SPEC-00-socle.md §3.4).
 */
@Component({
  selector: 'ea-compte-profil',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, EaField, EaAlert, EaIcon],
  template: `
    <p class="field__hint">
      L’identité portée par vos factures alex-app.fr. Depuis Obsidian, elle est publiée à partir de
      la fiche de l’avocat par défaut (réglages d’alex-app.fr, « Compte alex-app.fr »).
    </p>
    <form class="form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
      @if (error(); as message) {
        <ea-alert kind="error">{{ message }}</ea-alert>
      }
      @if (savedAt(); as saved) {
        <ea-alert kind="ok">
          Informations enregistrées le {{ saved }}.
          @if (next(); as path) {
            <a [href]="path" (click)="resume($event, path)">Reprendre là où vous en étiez</a>
          }
        </ea-alert>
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
        {{ busy() ? 'Enregistrement…' : 'Enregistrer' }}
      </button>

      @if (auth.account()?.billing?.updatedAt; as updatedAt) {
        <p class="field__hint">
          <ea-icon name="info" [size]="14" />
          Dernière modification le {{ stamp(updatedAt) }}. Ces informations restent dans votre
          compte : elles ne sont jamais transmises à un tiers.
        </p>
      }
    </form>
  `,
})
export default class ProfilPage {
  protected readonly auth = inject(AuthService);

  /** ?retour=/… : la page à reprendre après l'enregistrement (un chemin du site, jamais un autre hôte). */
  readonly retour = input('');
  protected readonly next = computed(() => (this.retour() ? safeReturnUrl(this.retour()) : null));
  private readonly router = inject(Router);

  /** Le chemin peut porter une requête : navigateByUrl, pas routerLink (qui l'encoderait). */
  protected resume(event: Event, path: string): void {
    event.preventDefault();
    void this.router.navigateByUrl(path);
  }

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly savedAt = signal<string | null>(null);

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

  protected stamp(iso: string): string {
    return textStamp(iso);
  }

  protected submit(): void {
    this.error.set(null);
    this.savedAt.set(null);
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
          this.savedAt.set(textStamp(billing.updatedAt ?? new Date().toISOString()));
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
