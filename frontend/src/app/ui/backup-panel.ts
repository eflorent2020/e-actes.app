import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';

import { EaAlert } from './alert';
import { EaIcon } from './icon';
import { AuthService } from '../auth/auth.service';
import type { AccountBackup } from '../auth/api';
import { authErrorMessage } from '../auth/auth-errors';
import { quarantineText, requestText } from '../auth/backup';

/**
 * La sauvegarde chiffrée sur la page du compte : les décisions qu'un poste ne peut pas prendre seul (BACKUP-SPEC.md
 * §7.6) — remplacer ou supprimer le miroir, confirmer ou rétablir une suppression massive mise en quarantaine. Rien
 * ne s'affiche si le compte n'a pas de sauvegarde ni rien en attente.
 */
@Component({
  selector: 'ea-backup-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert, EaIcon],
  template: `
    @if (state(); as s) {
      @if (s.mirror || s.confirmations.length) {
        <article class="card">
          <div class="card__icon"><ea-icon name="shield" [size]="22" /></div>
          <h3>La sauvegarde chiffrée</h3>
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          @for (c of s.confirmations; track c.id) {
            <ea-alert kind="error">
              <p>
                <strong>{{ text(c).title }}</strong>
              </p>
              <p>{{ text(c).detail }}</p>
              <p class="alert__note">
                <button
                  class="btn btn--primary btn--sm"
                  type="button"
                  [disabled]="busy()"
                  (click)="request(c.id, 'confirm')"
                >
                  {{ text(c).action }}
                </button>
                <button
                  class="btn btn--secondary btn--sm"
                  type="button"
                  [disabled]="busy()"
                  (click)="request(c.id, 'cancel')"
                >
                  Refuser
                </button>
              </p>
            </ea-alert>
          }
          @if (s.quarantine; as q) {
            <ea-alert [kind]="q.decision === 'RESTORE' ? 'info' : 'error'">
              <p>
                <strong>{{ quarantine(q).title }}</strong>
              </p>
              <p>{{ quarantine(q).detail }}</p>
              @if (q.decision === 'PENDING') {
                <p class="alert__note">
                  <button
                    class="btn btn--primary btn--sm"
                    type="button"
                    [disabled]="busy()"
                    (click)="decide(q.n, 'restore')"
                  >
                    Rétablir l’état d’avant
                  </button>
                  <button
                    class="btn btn--secondary btn--sm"
                    type="button"
                    [disabled]="busy()"
                    (click)="decide(q.n, 'confirm')"
                  >
                    C’était voulu : confirmer
                  </button>
                </p>
              }
            </ea-alert>
          }
          @if (!s.confirmations.length && !s.quarantine) {
            <p>
              Rien n’attend votre décision. Les fichiers se consultent et les postes s’appairent
              depuis Obsidian, qui seul détient la clé.
            </p>
          }
        </article>
      }
    }
  `,
})
export class EaBackupPanel implements OnInit {
  private readonly auth = inject(AuthService);
  protected readonly state = signal<AccountBackup | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly text = requestText;
  protected readonly quarantine = quarantineText;

  ngOnInit(): void {
    this.load();
  }

  protected request(id: string, decision: 'confirm' | 'cancel'): void {
    this.run(this.auth.decideBackupRequest(id, decision));
  }

  protected decide(n: number, decision: 'confirm' | 'restore'): void {
    this.run(this.auth.decideQuarantine(n, decision));
  }

  private run(call: ReturnType<AuthService['decideQuarantine']>): void {
    this.busy.set(true);
    this.error.set(null);
    call.subscribe({
      next: () => this.load(),
      error: (err) => {
        this.busy.set(false);
        this.error.set(authErrorMessage(err));
      },
    });
  }

  private load(): void {
    this.auth.backup().subscribe({
      next: (s) => {
        this.busy.set(false);
        this.state.set(s);
      },
      error: () => this.busy.set(false), // pas de sauvegarde visible : le bloc reste caché
    });
  }
}
