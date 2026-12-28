import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import type { Observable } from 'rxjs';

import { EaAlert } from './alert';
import { EaIcon } from './icon';
import { BackupApi } from '../api/backup.api';
import type { AccountBackup } from '../auth/api';
import { authErrorMessage } from '../auth/auth-errors';
import {
  bytes,
  deviceState,
  eventText,
  lastActivity,
  monthVolumes,
  percent,
  quarantineText,
  requestText,
  usagePath,
} from '../auth/backup';
import { textStamp } from '../auth/validators';

/**
 * La sauvegarde chiffrée sur la page du compte (BACKUP-SPEC.md §6.1), à partir de ce que le serveur en sait : jamais
 * un nom de fichier, un chemin ni un contenu. Les décisions qu'un poste ne peut pas prendre seul (§7.6) : remplacer
 * ou supprimer le miroir, confirmer ou rétablir une suppression massive mise en quarantaine. Ne s'affiche, si le
 * compte n'a ni sauvegarde ni rien en attente, qu'une phrase disant où l'activer.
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

          @if (s.vault; as v) {
            <p class="backup-summary">
              @if (activity(v, s.devices); as a) {
                <span
                  ><ea-icon name="clock" [size]="16" /> {{ a.label }} :
                  <strong>{{ stamp(a.at) }}</strong></span
                >
              }
              <span
                ><ea-icon name="cloud" [size]="16" /> Espace utilisé :
                <strong>{{ size(v.storedBytes) }}</strong> sur {{ size(v.quotaBytes) }} ({{
                  pct(v.storedBytes, v.quotaBytes)
                }}
                %)</span
              >
            </p>
            <ul class="card__list">
              <li>
                <ea-icon name="folder" [size]="16" />
                <span>
                  <strong>{{ v.displayLabel || 'Coffre sauvegardé' }}</strong> —
                  {{ v.files }} fichier{{ v.files > 1 ? 's' : '' }}, créé le
                  {{ stamp(v.createdAt) }}
                </span>
              </li>
              @if (v.pendingBytes > 0) {
                <li>
                  <ea-icon name="cloud" [size]="16" />
                  <span>
                    {{ size(v.pendingBytes) }} en attente de libération
                    @if (v.pendingUntil) {
                      (au plus tard le {{ stamp(v.pendingUntil) }})
                    }
                  </span>
                </li>
              }
              @if (v.lastCommitAt) {
                <li>
                  <ea-icon name="clock" [size]="16" />
                  <span
                    >Dernier envoi le {{ stamp(v.lastCommitAt)
                    }}{{ v.lastCommitDevice ? ', par « ' + v.lastCommitDevice + ' »' : '' }}</span
                  >
                </li>
              }
              @if (v.headPrint) {
                <li>
                  <ea-icon name="hash" [size]="16" />
                  <span
                    >Empreinte de la sauvegarde : <code>{{ v.headPrint }}</code> (la même s’affiche
                    dans Obsidian, réglages d’Alex)</span
                  >
                </li>
              }
              @if (v.rotationRequired) {
                <li>
                  <ea-icon name="key" [size]="16" />
                  <span
                    >Clés à renouveler après le retrait d’un appareil : fait automatiquement par le
                    prochain poste allumé.</span
                  >
                </li>
              } @else if (v.oldObjects > 0) {
                <li>
                  <ea-icon name="key" [size]="16" />
                  <span>
                    Rechiffrement après renouvellement des clés : {{ v.oldObjects }} fichier{{
                      v.oldObjects > 1 ? 's' : ''
                    }}
                    restant{{ v.oldObjects > 1 ? 's' : '' }}
                    @if (v.reencryptBefore) {
                      , terminé au plus tard le {{ stamp(v.reencryptBefore) }}
                    }
                  </span>
                </li>
              }
            </ul>

            @if (path(); as d) {
              <svg
                class="backup-usage"
                viewBox="0 0 300 60"
                preserveAspectRatio="none"
                role="img"
                aria-label="Espace utilisé, un point par jour"
              >
                <path
                  [attr.d]="d"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="2"
                  vector-effect="non-scaling-stroke"
                />
              </svg>
              <p class="field__hint">
                Espace utilisé sur 90 jours. Ce mois-ci : {{ size(month().up) }} envoyés,
                {{ size(month().down) }} téléchargés.
              </p>
            }

            @if (s.devices.length) {
              <h4>Postes qui synchronisent</h4>
              <ul class="card__list">
                @for (d of s.devices; track d.grantId) {
                  <li>
                    <ea-icon [name]="device(d).alert ? 'alert' : 'laptop'" [size]="16" />
                    <span>
                      <strong>{{ d.name }}</strong> — {{ device(d).text }}
                      @if (d.headPrint) {
                        ; empreinte vérifiée <code>{{ d.headPrint }}</code>
                      }
                    </span>
                  </li>
                }
              </ul>
            }

            @if (s.pairings.length) {
              <h4>Demandes d’appairage en cours</h4>
              <ul class="card__list">
                @for (p of s.pairings; track p.createdAt) {
                  <li>
                    <ea-icon name="clock" [size]="16" />
                    <span
                      >{{ p.deviceName }}, le {{ stamp(p.createdAt) }} — le code ne s’affiche que
                      sur un poste déjà relié.</span
                    >
                  </li>
                }
              </ul>
            }
          }

          @if (s.events.length) {
            <h4>Journal</h4>
            <ul class="card__list">
              @for (e of s.events.slice(0, 20); track $index) {
                <li>
                  <ea-icon name="info" [size]="16" /><span>{{ event(e) }}</span>
                </li>
              }
            </ul>
          }

          <p class="field__hint">
            Les fichiers se consultent et les postes s’appairent dans Obsidian seulement : lui seul
            détient la clé, alex-app.fr ne peut pas lire votre coffre. Gardez votre phrase de
            récupération notée et rangée : alex-app.fr ne peut pas la retrouver, et sans elle ni
            aucun poste relié, la sauvegarde est irrécupérable.
          </p>
        </article>
      } @else {
        <p class="field__hint">{{ none }}</p>
      }
    } @else if (loaded()) {
      <p class="field__hint">{{ none }}</p>
    }
  `,
})
export class EaBackupPanel implements OnInit {
  private readonly backup = inject(BackupApi);
  protected readonly state = signal<AccountBackup | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly loaded = signal(false);
  protected readonly none =
    'Aucune sauvegarde chiffrée sur ce compte. Elle s’active dans Obsidian : réglages d’alex-app.fr, « Sauvegarde chiffrée ».';
  protected readonly path = signal('');
  protected readonly month = signal({ up: 0, down: 0 });
  protected readonly text = requestText;
  protected readonly quarantine = quarantineText;
  protected readonly device = deviceState;
  protected readonly event = eventText;
  protected readonly size = bytes;
  protected readonly pct = percent;
  protected readonly stamp = textStamp;
  protected readonly activity = lastActivity;

  ngOnInit(): void {
    this.load();
  }

  protected request(id: string, decision: 'confirm' | 'cancel'): void {
    this.run(this.backup.decideRequest(id, decision));
  }

  protected decide(n: number, decision: 'confirm' | 'restore'): void {
    this.run(this.backup.decideQuarantine(n, decision));
  }

  private run(call: Observable<void>): void {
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
    this.backup.get().subscribe({
      next: (s) => {
        this.busy.set(false);
        this.loaded.set(true);
        this.state.set(s);
        this.path.set(usagePath(s.usage ?? [], 300, 60));
        this.month.set(monthVolumes(s.usage ?? [], new Date().toISOString().slice(0, 10)));
      },
      error: () => {
        this.busy.set(false);
        this.loaded.set(true); // pas de sauvegarde visible
      },
    });
  }
}
