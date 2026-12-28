import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaAlert } from '../../ui/alert';
import { EaBackupPanel } from '../../ui/backup-panel';
import { EaDevicesPanel } from '../../ui/devices-panel';
import { EaField } from '../../ui/field';
import { EaIcon } from '../../ui/icon';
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
import { ACCOUNT_TABS, type AccountTab, tabAfter, tabOf } from './tabs';

export const routeMeta: RouteMeta = {
  title: 'Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Votre compte alex-app.fr : informations de facturation, appareils reliés et sauvegarde chiffrée.',
    },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/**
 * La page du compte connecté, une interface de réglage en trois onglets (./tabs.ts) : Facturation (l'identité que
 * portent les factures alex-app.fr, écrite par PUT /api/account/billing, relue telle que le serveur la normalise),
 * Appareils (retrait d'un poste perdu ou volé), Sauvegardes (la sauvegarde chiffrée).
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
    EaField,
    EaAlert,
    EaIcon,
    EaBackupPanel,
    EaDevicesPanel,
  ],
  template: `
    <section class="section section--tight account-page">
      <div class="wrap wrap--narrow">
        <h1 class="account-page__title">Mon compte</h1>
        @if (!auth.checked()) {
          <p class="field__hint">Vérification de votre session…</p>
        } @else if (auth.account(); as account) {
          <p class="account-page__meta">
            <span><ea-icon name="mail" [size]="14" /> {{ account.email }}</span>
            @if (account.emailVerified) {
              <span><ea-icon name="check" [size]="14" /> adresse confirmée</span>
            } @else {
              <span>
                <ea-icon name="alert" [size]="14" /> adresse non confirmée —
                <a [routerLink]="ROUTES.connexion">ouvrez l’email de bienvenue</a>
              </span>
            }
            <span><ea-icon name="clock" [size]="14" /> créé le {{ stamp(account.createdAt) }}</span>
          </p>

          <div class="tabs" role="tablist" aria-label="Rubriques du compte">
            @for (t of tabs; track t.id) {
              <button
                class="tabs__tab"
                type="button"
                role="tab"
                [id]="'tab-' + t.id"
                [attr.aria-selected]="tab() === t.id"
                [attr.aria-controls]="'panel-' + t.id"
                [attr.tabindex]="tab() === t.id ? 0 : -1"
                (click)="select(t.id)"
                (keydown)="key($event)"
              >
                <ea-icon [name]="t.icon" [size]="16" /> {{ t.label }}
              </button>
            }
          </div>

          <div
            class="tabs__panel"
            role="tabpanel"
            [id]="'panel-' + tab()"
            [attr.aria-labelledby]="'tab-' + tab()"
          >
            @switch (tab()) {
              @case ('appareils') {
                <ea-devices-panel />
              }
              @case ('sauvegardes') {
                <ea-backup-panel />
              }
              @default {
                <p class="field__hint">
                  L’identité portée par vos factures alex-app.fr. Depuis Obsidian, elle est publiée
                  à partir de la fiche de l’avocat par défaut (réglages d’alex-app.fr, « Compte
                  alex-app.fr »).
                </p>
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

                  @if (account.billing?.updatedAt; as updatedAt) {
                    <p class="field__hint">
                      <ea-icon name="info" [size]="14" />
                      Dernière modification le {{ stamp(updatedAt) }}. Ces informations
                      restent dans votre compte : elles ne sont jamais transmises à un tiers.
                    </p>
                  }
                </form>
              }
            }
          </div>
        } @else {
          <ea-alert kind="info">
            <p>Connectez-vous pour accéder à votre compte.</p>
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
  private readonly router = inject(Router);

  /** Les rubriques, chacune à son adresse (/compte#appareils : lien des courriels d'alerte et du plugin). */
  protected readonly tabs = ACCOUNT_TABS;
  private readonly fragment = toSignal(inject(ActivatedRoute).fragment, { initialValue: null });
  protected readonly tab = computed(() => tabOf(this.fragment()));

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

  protected select(id: AccountTab): void {
    void this.router.navigate([], { fragment: id, replaceUrl: true });
  }

  /** Flèches gauche / droite, Début, Fin : d'un onglet à l'autre (motif ARIA des onglets). */
  protected key(event: KeyboardEvent): void {
    const next = tabAfter(this.tab(), event.key);
    if (!next) return;
    event.preventDefault();
    this.select(next);
    document.getElementById('tab-' + next)?.focus();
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
