import { ChangeDetectionStrategy, Component, effect, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../ui/alert';
import { EaBackupPanel } from '../../ui/backup-panel';
import { EaDevicesPanel } from '../../ui/devices-panel';
import { EaField } from '../../ui/field';
import { EaIcon } from '../../ui/icon';
import { PageHero, SectionHead } from '../../ui/page-hero';
import { AuthService } from '../../auth/auth.service';
import type { BillingProfile } from '../../auth/api';
import { applyServerErrors, authErrorMessage } from '../../auth/auth-errors';
import {
  fieldErrorText,
  notEmptyValidator,
  siretValidator,
  sirenValidator,
  textStamp,
  vatValidator,
} from '../../auth/validators';
import { ROUTES } from '../../routes';

export const routeMeta: RouteMeta = {
  title: 'Mon compte · e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Les informations de facturation de votre compte e-actes.app : raison sociale, adresse de facturation, SIREN, SIRET et numéro de TVA intracommunautaire.',
    },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/**
 * La page du compte connecté : l'identité de facturation que portent les factures e-actes.app. Écrite par
 * PUT /api/account/billing (`eactes.billing_profile`), relue telle que le serveur la normalise.
 *
 * Pré-rendu : la sonde de session ne part que dans le navigateur, donc le build rend l'état « vérification »,
 * puis une fois hydraté soit l'invitation à se connecter, soit le formulaire prérempli.
 */
@Component({
  selector: 'ea-compte',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    ReactiveFormsModule,
    PageHero,
    SectionHead,
    EaField,
    EaAlert,
    EaIcon,
    EaBackupPanel,
  ],
  template: `
    <ea-page-hero eyebrow="Votre compte">
      <span heading>Identité <em>de facturation</em></span>
      <span lede>
        Ce que vos factures doivent porter. Le SIREN et le SIRET sont contrôlés à l’enregistrement :
        une facture assise sur une clé fausse ne se justifie pas.
      </span>
    </ea-page-hero>

    <section class="section section--tight" aria-labelledby="billing-h">
      <div class="wrap wrap--narrow">
        @if (!auth.checked()) {
          <p class="lede">Vérification de votre session…</p>
        } @else if (auth.account(); as account) {
          <p>
            <a class="btn btn--secondary btn--sm" href="/compte#appareils">
              <ea-icon name="alert" [size]="14" /> Appareil perdu ou volé ?
            </a>
          </p>
          <article class="card">
            <div class="card__icon"><ea-icon name="scales" [size]="22" /></div>
            <h3>Le compte</h3>
            <ul class="card__list">
              <li>
                <ea-icon name="mail" [size]="16" /><span>{{ account.email }}</span>
              </li>
              <li>
                @if (account.emailVerified) {
                  <ea-icon name="check" [size]="16" />
                  <span>Adresse email confirmée</span>
                } @else {
                  <ea-icon name="alert" [size]="16" />
                  <span>
                    Adresse non confirmée —
                    <a [routerLink]="ROUTES.connexion">ouvrez l’email de bienvenue</a>
                  </span>
                }
              </li>
              <li>
                <ea-icon name="clock" [size]="16" />
                <span>Compte créé le {{ stamp(account.createdAt) }}</span>
              </li>
            </ul>
          </article>

          <ea-devices-panel />
          <ea-backup-panel />

          <ea-section-head headingId="billing-h" eyebrow="Facturation">
            Informations <em>de facturation</em>
          </ea-section-head>

          <form class="form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
            @if (error(); as message) {
              <ea-alert kind="error">{{ message }}</ea-alert>
            }
            @if (savedAt(); as saved) {
              <ea-alert kind="ok">Informations enregistrées le {{ saved }}.</ea-alert>
            }

            <ea-field
              label="Raison sociale"
              id="company"
              [control]="form.controls.company"
              autocomplete="organization"
              placeholder="SCP Florent & Associés"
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
                placeholder="18 rue de la Loi&#10;75007 Paris"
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
              placeholder="123 456 782"
              hint="9 chiffres. Les séparateurs sont acceptés : ils sont retirés à l’enregistrement."
            />
            <ea-field
              label="SIRET (facultatif)"
              id="siret"
              [control]="form.controls.siret"
              autocomplete="off"
              placeholder="123 456 782 10001"
              hint="14 chiffres, commençant par le SIREN ci-dessus."
            />
            <ea-field
              label="N° de TVA intracommunautaire (facultatif)"
              id="vatNumber"
              [control]="form.controls.vatNumber"
              autocomplete="off"
              placeholder="FR 72 123 456 782"
              hint="Forme française : FR, 2 chiffres, puis les 9 chiffres du SIREN."
            />

            <button class="btn btn--primary btn--lg" type="submit" [disabled]="busy()">
              {{ busy() ? 'Enregistrement…' : 'Enregistrer' }}
              <ea-icon name="arrow-right" [size]="16" />
            </button>

            @if (account.billing; as billing) {
              <p class="field__hint">
                <ea-icon name="info" [size]="14" />
                Dernière modification le {{ stamp(billing.updatedAt) }}. Ces informations restent
                votre compte : elles ne sont jamais transmises à un tiers.
              </p>
            }
          </form>
        } @else {
          <ea-alert kind="info">
            <p>Connectez-vous pour saisir vos informations de facturation.</p>
            <p class="alert__note">
              <a class="btn btn--primary btn--sm" [routerLink]="ROUTES.connexion">Se connecter</a>
              <a class="btn btn--secondary btn--sm" [routerLink]="ROUTES.inscription"
                >Créer un compte</a
              >
            </p>
          </ea-alert>
        }
      </div>
    </section>
  `,
})
export default class ComptePage {
  protected readonly ROUTES = ROUTES;
  protected readonly auth = inject(AuthService);

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly savedAt = signal<string | null>(null);

  protected readonly form = new FormGroup({
    company: new FormControl('', { nonNullable: true, validators: [notEmptyValidator] }),
    address: new FormControl('', { nonNullable: true, validators: [notEmptyValidator] }),
    siren: new FormControl('', { nonNullable: true, validators: [sirenValidator] }),
    siret: new FormControl('', {
      nonNullable: true,
      validators: [siretValidator(() => this.form.controls.siren.value)],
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
          this.savedAt.set(textStamp(billing.updatedAt));
        },
        error: (err) => {
          this.busy.set(false);
          if (!applyServerErrors(this.form, err)) this.error.set(authErrorMessage(err));
        },
      });
  }

  private fill(billing: BillingProfile | null): void {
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
