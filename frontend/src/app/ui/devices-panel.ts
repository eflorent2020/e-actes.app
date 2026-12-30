import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';

import { EaAlert } from './alert';
import { EaIcon } from './icon';
import { AccountApi } from '../api/account.api';
import type { Device } from '../auth/api';
import { authErrorMessage } from '../auth/auth-errors';
import { deviceLine, liveDevices } from '../auth/backup';

/**
 * « Appareil perdu ou volé ? » (BACKUP-SPEC.md §7.7) : les apps de bureau reliées au compte, retirées en un clic et
 * une seule confirmation (la vitesse prime). Ce que le retrait fait et ne fait pas est dit avant de confirmer.
 */
@Component({
  selector: 'ea-devices-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert, EaIcon],
  template: `
    @if (devices(); as list) {
      @if (list.length) {
        <article class="card">
          <div class="card__icon"><ea-icon name="alert" [size]="22" /></div>
          <h2>Appareil perdu ou volé ?</h2>
          <p>
            Retirez-le : il perd immédiatement l’accès, y compris aux sauvegardes et à sa clé de
            l’assistant IA, et les clés de la sauvegarde sont renouvelées par l’un de vos autres
            postes. Les fichiers déjà présents sur l’appareil ne sont protégés que par le
            chiffrement de son disque.
          </p>
          <p class="field__hint">
            Une autorisation se prolonge seule tant que l’appareil sert, et expire après 90 jours sans usage ; sa clé de
            l’assistant IA est renouvelée automatiquement.
          </p>
          @if (error(); as message) {
            <ea-alert kind="error">{{ message }}</ea-alert>
          }
          @if (done(); as name) {
            <ea-alert kind="ok">« {{ name }} » a été retiré.</ea-alert>
          }
          <ul class="card__list">
            @for (d of list; track d.id) {
              <li>
                <ea-icon name="clock" [size]="16" />
                <span>
                  <strong>{{ d.name }}</strong> — {{ line(d) }}
                  @if (pending() === d.id) {
                    <span class="alert__note">
                      <label>
                        <input type="checkbox" [checked]="wipe()" (change)="wipe.set(!wipe())" />
                        Effacer aussi le coffre sur cet appareil s’il se reconnecte (au mieux)
                      </label>
                      <button
                        class="btn btn--primary btn--sm"
                        type="button"
                        [disabled]="busy()"
                        (click)="revoke(d)"
                      >
                        Confirmer le retrait
                      </button>
                      <button
                        class="btn btn--secondary btn--sm"
                        type="button"
                        (click)="pending.set(null)"
                      >
                        Annuler
                      </button>
                    </span>
                  } @else {
                    <button class="btn btn--secondary btn--sm" type="button" (click)="ask(d.id)">
                      Retirer
                    </button>
                  }
                </span>
              </li>
            }
          </ul>
        </article>
      } @else {
        <p class="field__hint">
          Aucun appareil relié. Une app de bureau (Obsidian, avec le plugin alex-app.fr) apparaît
          ici une fois connectée au compte.
        </p>
      }
    }
  `,
})
export class EaDevicesPanel implements OnInit {
  private readonly account = inject(AccountApi);
  protected readonly devices = signal<Device[] | null>(null);
  protected readonly pending = signal<string | null>(null);
  protected readonly wipe = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly done = signal<string | null>(null);
  protected readonly line = deviceLine;

  ngOnInit(): void {
    this.load();
  }

  protected ask(id: string): void {
    this.pending.set(id);
    this.wipe.set(false);
    this.done.set(null);
  }

  protected revoke(d: Device): void {
    this.busy.set(true);
    this.error.set(null);
    this.account.revokeDevice(d.id, this.wipe()).subscribe({
      next: () => {
        this.busy.set(false);
        this.pending.set(null);
        this.done.set(d.name);
        this.load();
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(authErrorMessage(err));
      },
    });
  }

  private load(): void {
    this.account.devices().subscribe({
      next: (list) => this.devices.set(liveDevices(list)),
      error: () => this.devices.set([]),
    });
  }
}
