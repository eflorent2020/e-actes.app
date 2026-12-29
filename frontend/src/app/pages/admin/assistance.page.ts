import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import {
  AssistanceApi,
  assistanceState,
  type AdminAssistanceRequest,
} from '../../api/assistance.api';
import { authErrorMessage } from '../../auth/auth-errors';
import { EaAlert } from '../../ui/alert';
import { dateTime } from '../../ui/data/format';
import { EaEmpty } from '../../ui/states';

export const routeMeta: RouteMeta = {
  title: 'Assistance · Administration · alex-app.fr',
};

/**
 * Les demandes d'assistance à distance : « Se connecter » prend la demande (journal d'administration) puis ouvre
 * RustDesk sur ce poste, connecté à l'identifiant du client (`rustdesk://connection/new/<id>`) ; « Terminer » clôt
 * la session. RustDesk doit être installé sur le poste de l'administrateur, réglé sur le même serveur.
 */
@Component({
  selector: 'ea-admin-assistance',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert, EaEmpty],
  template: `
    <h1 class="admin__title">Assistance à distance</h1>
    <p class="field__hint">
      Une demande attend une heure. « Se connecter » la prend et ouvre RustDesk sur ce poste ; le
      client accepte la connexion de son côté.
    </p>
    @if (error(); as message) {
      <ea-alert kind="error">{{ message }}</ea-alert>
    }
    @if (requests(); as list) {
      @if (list.length) {
        <div class="data-table">
          <table>
            <thead>
              <tr>
                <th scope="col">Demande</th>
                <th scope="col">Client</th>
                <th scope="col">Identifiant</th>
                <th scope="col">Motif</th>
                <th scope="col">État</th>
                <th scope="col"><span class="visually-hidden">Actions</span></th>
              </tr>
            </thead>
            <tbody>
              @for (r of list; track r.id) {
                <tr>
                  <td>{{ when(r.createdAt) }}</td>
                  <td>
                    {{ r.email }}
                    @if (r.company) {
                      <br /><small>{{ r.company }}</small>
                    }
                  </td>
                  <td>
                    <code>{{ r.rustdeskId }}</code>
                  </td>
                  <td>{{ r.reason }}</td>
                  <td>
                    {{ state(r) }}
                    @if (r.startedBy) {
                      <br /><small>{{ r.startedBy }}</small>
                    }
                  </td>
                  <td>
                    @if (r.open) {
                      <button class="btn btn--primary btn--sm" type="button" (click)="start(r)">
                        Se connecter
                      </button>
                    } @else if (r.startedAt && !r.endedAt) {
                      <a class="btn btn--secondary btn--sm" [href]="r.link">Rouvrir RustDesk</a>
                      <button class="btn btn--secondary btn--sm" type="button" (click)="end(r)">
                        Terminer
                      </button>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      } @else {
        <ea-empty title="Aucune demande" icon="lifebuoy">
          <p>Les demandes faites depuis « Mon compte → Aide » apparaissent ici.</p>
        </ea-empty>
      }
    }
  `,
})
export default class AdminAssistancePage implements OnInit {
  private readonly api = inject(AssistanceApi);
  protected readonly requests = signal<AdminAssistanceRequest[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly when = dateTime;

  ngOnInit(): void {
    this.load();
  }

  protected state(r: AdminAssistanceRequest): string {
    return assistanceState(r);
  }

  protected start(r: AdminAssistanceRequest): void {
    this.error.set(null);
    this.api.adminStart(r.id).subscribe({
      next: (taken) => {
        window.location.href = taken.link; // ouvre RustDesk sur ce poste
        this.load();
      },
      error: (err) => {
        this.error.set(authErrorMessage(err));
        this.load();
      },
    });
  }

  protected end(r: AdminAssistanceRequest): void {
    this.api
      .adminEnd(r.id)
      .subscribe({
        next: () => this.load(),
        error: (err) => this.error.set(authErrorMessage(err)),
      });
  }

  private load(): void {
    this.api
      .adminList()
      .subscribe({ next: (l) => this.requests.set(l), error: () => this.requests.set([]) });
  }
}
