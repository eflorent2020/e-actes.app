import { Injectable, inject } from '@angular/core';
import type { Observable } from 'rxjs';

import { ApiClient } from './http';
import type {
  LlmApiKey,
  LlmClientConfig,
  LlmKeyCreated,
  LlmKeyRequest,
  LlmRequestLine,
  LlmUsageHistory,
  LlmWallet,
} from './types';

/** Lien direct de l'export CSV des requêtes (cookie de session). */
export function usageCsvUrl(from?: string, to?: string): string {
  const q = new URLSearchParams();
  if (from) q.set('from', from);
  if (to) q.set('to', to);
  const query = q.toString();
  return `/api/account/llm/usage.csv${query ? '?' + query : ''}`;
}

/** L'assistant IA du compte (tag « Model router — account ») : consommation, crédits, clés, alertes, Copilot. */
@Injectable({ providedIn: 'root' })
export class LlmApi {
  private readonly api = inject(ApiClient);

  usage(): Observable<LlmUsageHistory> {
    return this.api.get<LlmUsageHistory>('/account/llm/usage');
  }

  /** Journal des requêtes, du plus récent ; `before` : la date de la dernière ligne déjà affichée. */
  requests(before?: string, limit = 50): Observable<LlmRequestLine[]> {
    return this.api.get<LlmRequestLine[]>('/account/llm/requests', { before, limit });
  }

  /** Portefeuille : solde, lots, mouvements page par page (`cursor` : `next_cursor` de la page précédente). */
  wallet(cursor?: number): Observable<LlmWallet> {
    return this.api.get<LlmWallet>('/account/llm/wallet', { cursor });
  }

  keys(): Observable<LlmApiKey[]> {
    return this.api.get<LlmApiKey[]>('/account/llm/keys');
  }

  /** La clé en clair n'existe que dans cette réponse (affichée une fois). */
  createKey(body: LlmKeyRequest): Observable<LlmKeyCreated> {
    return this.api.post<LlmKeyCreated>('/account/llm/keys', body);
  }

  /** Nom, budget propre, modèles autorisés (la durée ne change pas). */
  updateKey(id: string, body: Partial<LlmKeyRequest>): Observable<LlmApiKey> {
    return this.api.patch<LlmApiKey>(`/account/llm/keys/${encodeURIComponent(id)}`, body);
  }

  revokeKey(id: string): Observable<void> {
    return this.api.delete<void>(`/account/llm/keys/${encodeURIComponent(id)}`);
  }

  setAlertsOptOut(optOut: boolean): Observable<void> {
    return this.api.put<void>('/account/llm/alerts', { optOut });
  }

  config(): Observable<LlmClientConfig> {
    return this.api.get<LlmClientConfig>('/account/llm/config');
  }
}
