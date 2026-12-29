import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import {
  ASSISTANCE_CLIENT_URL,
  AssistanceApi,
  assistanceState,
  type Assistance,
  type AssistanceRequest,
} from '../../../api/assistance.api';
import { authErrorMessage } from '../../../auth/auth-errors';
import { EaAlert } from '../../../ui/alert';
import { EaIcon } from '../../../ui/icon';
import { dateTime } from '../../../ui/data/format';

export const routeMeta: RouteMeta = {
  title: 'Assistance à distance · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Demander une assistance à distance : un membre de l’équipe alex-app.fr voit votre écran, avec votre accord.',
    },
  ],
};

/**
 * Assistance à distance (RustDesk, serveur d'alex-app.fr), en legal design : ce qui se passe, en trois étapes
 * numérotées, l'accord explicite avant toute demande, ce que l'équipe voit et comment couper. Le client Windows est
 * préréglé (nom de fichier) ; macOS et Linux : réglages à recopier.
 */
@Component({
  selector: 'ea-compte-assistance',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert, EaIcon],
  template: `
    <article class="card">
      <div class="card__icon"><ea-icon name="lifebuoy" [size]="22" /></div>
      <h2>Assistance à distance</h2>
      <p>
        Un membre de l’équipe alex-app.fr voit votre écran et vous guide.
        <strong>Seulement quand vous le demandez</strong>, et vous pouvez couper à tout moment.
      </p>

      @if (data(); as a) {
        @if (!a.available) {
          <ea-alert kind="info">
            L’assistance à distance n’est pas disponible pour l’instant. Écrivez-nous depuis la page
            de contact.
          </ea-alert>
        } @else {
          <ol class="steps">
            <li>
              <h3>Téléchargez l’assistance</h3>
              <p>
                <a class="btn btn--primary" [href]="clientUrl" download>
                  <ea-icon name="external" [size]="16" /> Télécharger pour Windows
                </a>
              </p>
              <p class="field__hint">
                RustDesk {{ a.clientVersion }}, logiciel libre, déjà réglé sur le serveur
                d’alex-app.fr. Rien à installer : lancez le fichier.
              </p>
              <details>
                <summary>macOS ou Linux</summary>
                <p>
                  Installez RustDesk depuis
                  <a href="https://rustdesk.com/download" target="_blank" rel="noopener"
                    >rustdesk.com</a
                  >, puis dans Réglages → Réseau, indiquez :
                </p>
                <ul>
                  <li>
                    Serveur d’identifiants : <code>{{ a.host }}</code>
                  </li>
                  <li>
                    Clé : <code>{{ a.key }}</code>
                  </li>
                </ul>
              </details>
            </li>
            <li>
              <h3>Notez votre identifiant</h3>
              <p>L’assistance affiche un identifiant à 9 chiffres (ex. 123 456 789).</p>
            </li>
            <li>
              <h3>Demandez la session</h3>
              @if (error(); as message) {
                <ea-alert kind="error">{{ message }}</ea-alert>
              }
              @if (sent()) {
                <ea-alert kind="ok">
                  Demande envoyée. Gardez l’assistance ouverte : elle vous demandera d’accepter la
                  connexion.
                </ea-alert>
              }
              <form class="form" (submit)="$event.preventDefault(); ask()">
                <label class="field">
                  <span class="field__label">Votre identifiant</span>
                  <input
                    class="input"
                    inputmode="numeric"
                    autocomplete="off"
                    [value]="rustdeskId()"
                    (input)="rustdeskId.set($any($event.target).value)"
                    required
                  />
                </label>
                <label class="field">
                  <span class="field__label">Le problème, en quelques mots</span>
                  <textarea
                    class="input"
                    rows="3"
                    maxlength="500"
                    [value]="reason()"
                    (input)="reason.set($any($event.target).value)"
                    required
                  ></textarea>
                </label>
                <label class="check">
                  <input type="checkbox" [checked]="consent()" (change)="consent.set(!consent())" />
                  <span>
                    J’autorise alex-app.fr à voir mon écran pendant cette session. Je peux
                    l’interrompre à tout moment.
                  </span>
                </label>
                <button class="btn btn--primary" type="submit" [disabled]="busy() || !consent()">
                  Demander l’assistance
                </button>
              </form>
            </li>
          </ol>

          <h3>Pendant la session</h3>
          <ul class="card__list">
            <li>
              <ea-icon name="check" [size]="16" />
              <span>Vous acceptez la connexion dans l’assistance : rien ne se fait sans vous.</span>
            </li>
            <li>
              <ea-icon name="lock" [size]="16" />
              <span>
                Secret professionnel : fermez avant la session les documents sans rapport avec le
                problème. La session est chiffrée de bout en bout.
              </span>
            </li>
            <li>
              <ea-icon name="cross" [size]="16" />
              <span>Pour couper : fermez la fenêtre de l’assistance.</span>
            </li>
          </ul>
        }

        @if (a.requests.length) {
          <h3>Mes demandes</h3>
          <ul class="card__list">
            @for (r of a.requests; track r.id) {
              <li>
                <ea-icon name="clock" [size]="16" />
                <span>
                  <strong>{{ state(r) }}</strong> — {{ when(r.createdAt) }} — {{ r.reason }}
                  @if (state(r) === 'En attente') {
                    <button class="btn btn--secondary btn--sm" type="button" (click)="cancel(r)">
                      Annuler
                    </button>
                  }
                </span>
              </li>
            }
          </ul>
        }
      }
    </article>
  `,
})
export default class AssistancePage implements OnInit {
  private readonly api = inject(AssistanceApi);
  protected readonly clientUrl = ASSISTANCE_CLIENT_URL;
  protected readonly data = signal<Assistance | null>(null);
  protected readonly rustdeskId = signal('');
  protected readonly reason = signal('');
  protected readonly consent = signal(false);
  protected readonly busy = signal(false);
  protected readonly sent = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly when = dateTime;

  ngOnInit(): void {
    this.load();
  }

  protected state(r: AssistanceRequest): string {
    return assistanceState(r);
  }

  protected ask(): void {
    this.busy.set(true);
    this.error.set(null);
    this.sent.set(false);
    this.api.ask(this.rustdeskId(), this.reason(), this.consent()).subscribe({
      next: () => {
        this.busy.set(false);
        this.sent.set(true);
        this.consent.set(false);
        this.load();
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(authErrorMessage(err));
      },
    });
  }

  protected cancel(r: AssistanceRequest): void {
    this.api
      .cancel(r.id)
      .subscribe({
        next: () => this.load(),
        error: (err) => this.error.set(authErrorMessage(err)),
      });
  }

  private load(): void {
    this.api.get().subscribe({ next: (a) => this.data.set(a), error: () => this.data.set(null) });
  }
}
