import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { AccountApi } from '../../api/account.api';
import { EaAlert } from '../../ui/alert';
import { AuthShell } from '../../ui/auth-shell';
import { EaIcon } from '../../ui/icon';
import { AuthService } from '../../auth/auth.service';
import { authErrorMessage, hasCode } from '../../auth/auth-errors';
import { isToken } from '../../auth/validators';
import { ROUTES } from '../../routes';

export const routeMeta: RouteMeta = {
  title: 'Supprimer votre compte · alex-app.fr',
  meta: [
    { name: 'description', content: 'Confirmez la suppression définitive de votre compte.' },
    { name: 'robots', content: 'noindex, follow' },
  ],
};

/**
 * La page du lien email de suppression (CONFIRM_DELETION, ?token=…, valable 30 min). POST
 * /api/account/deletion/confirm uniquement au clic (les scanners de messagerie prefetchent les liens) ;
 * fonctionne sans session, le lien pouvant être ouvert sur un autre appareil.
 */
@Component({
  selector: 'ea-supprimer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, AuthShell, EaAlert, EaIcon],
  template: `
    <ea-auth-shell eyebrow="Votre compte">
      <span heading>
        @if (done()) {
          Compte supprimé
        } @else {
          Supprimer votre compte
        }
      </span>
      <span lede>
        @if (done()) {
          Votre compte et ses données ont été effacés. Un dernier email vous le confirme.
        } @else {
          Cette action est définitive : elle ne peut pas être annulée.
        }
      </span>

      @if (!tokenOk() || invalidLink()) {
        <div class="sent">
          <span class="sent__icon sent__icon--warn"><ea-icon name="alert" [size]="26" /></span>
          <p>
            Ce lien n’est pas valide. Il a peut-être expiré — il vaut <strong>30 minutes</strong> —
            ou a déjà servi. Rien n’a été supprimé : refaites la demande depuis la sécurité du
            compte.
          </p>
          <a class="btn btn--primary btn--block" [routerLink]="ROUTES.compteSecurite">
            Sécurité du compte
            <ea-icon name="arrow-right" [size]="16" />
          </a>
        </div>
      } @else if (done()) {
        <div class="sent">
          <span class="sent__icon sent__icon--ok"><ea-icon name="check" [size]="26" /></span>
          <p>
            Les applications de bureau reliées ne peuvent plus se connecter. Vos fichiers restent
            sur vos postes : rien n’y est effacé.
          </p>
          <a class="btn btn--secondary btn--block" [routerLink]="ROUTES.accueil">
            Retour à l’accueil
          </a>
        </div>
      } @else {
        <div class="form">
          <ea-alert kind="info">
            <p>La suppression efface :</p>
            <ul>
              <li>votre compte, votre identité de facturation et vos sessions ;</li>
              <li>les autorisations des applications de bureau ;</li>
              <li>la sauvegarde chiffrée conservée sur nos serveurs ;</li>
              <li>vos abonnements en cours, arrêtés sans renouvellement.</li>
            </ul>
            <p class="alert__note">
              Les factures déjà émises sont conservées le temps imposé par la loi.
            </p>
          </ea-alert>
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          <button
            type="button"
            class="btn btn--danger btn--block btn--lg"
            (click)="confirm()"
            [class.is-loading]="busy()"
            [disabled]="busy()"
          >
            Supprimer définitivement mon compte
          </button>
          <p class="xs mute-3">
            Vous avez changé d’avis ? Fermez simplement cette page : le lien expirera seul.
          </p>
        </div>
      }
    </ea-auth-shell>
  `,
})
export default class SupprimerPage {
  protected readonly ROUTES = ROUTES;

  /** Le jeton du lien email, lié depuis l'URL (?token=…) par withComponentInputBinding. */
  readonly token = input('');
  protected readonly tokenOk = computed(() => isToken(this.token()));

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly done = signal(false);
  protected readonly invalidLink = signal(false);

  private readonly account = inject(AccountApi);
  private readonly auth = inject(AuthService);

  protected confirm(): void {
    this.error.set(null);
    this.busy.set(true);
    this.account.confirmDeletion(this.token()).subscribe({
      next: () => {
        this.busy.set(false);
        this.done.set(true);
        this.auth.forget();
      },
      error: (err) => {
        this.busy.set(false);
        if (hasCode(err, 'INVALID_TOKEN')) this.invalidLink.set(true);
        else this.error.set(authErrorMessage(err));
      },
    });
  }
}
