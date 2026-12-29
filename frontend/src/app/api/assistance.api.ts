import { Injectable, inject } from '@angular/core';
import type { Observable } from 'rxjs';

import { ApiClient } from './http';

/** Une demande d'assistance à distance, vue par son client. */
export interface AssistanceRequest {
  id: string;
  rustdeskId: string;
  reason: string;
  createdAt: string;
  expiresAt: string;
  cancelledAt: string | null;
  startedAt: string | null;
  endedAt: string | null;
}

/** L'assistance à distance du compte : serveur RustDesk configuré, réglages manuels, demandes. */
export interface Assistance {
  available: boolean;
  host: string | null;
  key: string | null;
  clientVersion: string | null;
  requests: AssistanceRequest[];
}

/** Une demande vue de la console : client, lien qui ouvre RustDesk connecté à lui. */
export interface AdminAssistanceRequest extends AssistanceRequest {
  email: string;
  company: string | null;
  startedBy: string | null;
  open: boolean;
  link: string;
}

/** Le client RustDesk pour Windows, préréglé (même origine : cookie de session). */
export const ASSISTANCE_CLIENT_URL = '/api/account/assistance/client';

@Injectable({ providedIn: 'root' })
export class AssistanceApi {
  private readonly api = inject(ApiClient);

  get(): Observable<Assistance> {
    return this.api.get<Assistance>('/account/assistance');
  }

  ask(rustdeskId: string, reason: string, consent: boolean): Observable<AssistanceRequest> {
    return this.api.post<AssistanceRequest>('/account/assistance', { rustdeskId, reason, consent });
  }

  cancel(id: string): Observable<void> {
    return this.api.post<void>(`/account/assistance/${encodeURIComponent(id)}/cancel`);
  }

  adminList(): Observable<AdminAssistanceRequest[]> {
    return this.api.get<AdminAssistanceRequest[]>('/admin/assistance');
  }

  adminStart(id: string): Observable<AdminAssistanceRequest> {
    return this.api.post<AdminAssistanceRequest>(
      `/admin/assistance/${encodeURIComponent(id)}/start`,
    );
  }

  adminEnd(id: string): Observable<AdminAssistanceRequest> {
    return this.api.post<AdminAssistanceRequest>(`/admin/assistance/${encodeURIComponent(id)}/end`);
  }
}

/** État d'une demande, en mots. (fonction pure, testée) */
export function assistanceState(r: AssistanceRequest, now = Date.now()): string {
  if (r.endedAt) return 'Terminée';
  if (r.startedAt) return 'En cours';
  if (r.cancelledAt) return 'Annulée';
  if (new Date(r.expiresAt).getTime() <= now) return 'Expirée';
  return 'En attente';
}
