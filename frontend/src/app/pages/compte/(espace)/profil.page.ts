import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { Router } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import type { BillingProfile } from '../../../auth/api';
import { AuthService } from '../../../auth/auth.service';
import { safeReturnUrl, textStamp } from '../../../auth/validators';
import { ROUTES } from '../../../routes';
import { EaAlert } from '../../../ui/alert';
import { EaBillingProfileForm } from '../../../ui/billing-profile-form';
import { EaIcon } from '../../../ui/icon';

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
 * L'identité de facturation (SPEC-10-espace-client.md §8) : exigée avant tout achat, un essai par SIREN, appliquée
 * aux prochaines factures. `?retour=` : la page à reprendre une fois le profil enregistré (souscription refusée en
 * `BILLING_PROFILE_REQUIRED`).
 */
@Component({
  selector: 'ea-compte-profil',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert, EaIcon, EaBillingProfileForm],
  template: `
    <div class="form">
      <p class="field__hint">
        L’identité portée par vos factures alex-app.fr. Elle est
        <strong>exigée avant tout achat</strong>
        (vente entre professionnels) ; l’essai gratuit est accordé une fois par cabinet (SIREN). Une
        modification s’applique aux prochaines factures : celles déjà émises ne changent pas.
      </p>
      <p class="field__hint">
        Depuis Obsidian, elle est publiée à partir de la fiche de l’avocat par défaut (réglages
        d’alex-app.fr, « Compte alex-app.fr »).
      </p>
      @if (savedAt(); as saved) {
        <ea-alert kind="ok">
          Informations enregistrées le {{ saved }}.
          @if (next(); as path) {
            <a [href]="path" (click)="resume($event, path)">Reprendre là où vous en étiez</a>
          }
        </ea-alert>
      }
      <ea-billing-profile-form (saved)="onSaved($event)" />
      @if (auth.account()?.billing?.updatedAt; as updatedAt) {
        <p class="field__hint">
          <ea-icon name="info" [size]="14" />
          Dernière modification le {{ stamp(updatedAt) }}. Ces informations restent dans votre
          compte : elles ne sont jamais transmises à un tiers.
        </p>
      }
    </div>
  `,
})
export default class ProfilPage {
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  /** ?retour=/… : la page à reprendre après l'enregistrement (un chemin du site, jamais un autre hôte). */
  readonly retour = input('');
  protected readonly next = computed(() => (this.retour() ? safeReturnUrl(this.retour()) : null));
  protected readonly savedAt = signal<string | null>(null);
  protected readonly stamp = textStamp;

  /** Enregistré : la page à reprendre (?retour=), sinon l'abonnement, étape suivante. */
  protected onSaved(billing: BillingProfile): void {
    this.savedAt.set(textStamp(billing.updatedAt ?? new Date().toISOString()));
    void this.router.navigateByUrl(this.next() ?? ROUTES.compteAbonnement);
  }

  /** Le chemin peut porter une requête : navigateByUrl, pas routerLink (qui l'encoderait). */
  protected resume(event: Event, path: string): void {
    event.preventDefault();
    void this.router.navigateByUrl(path);
  }
}
