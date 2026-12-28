/**
 * Crédits, clés API et Copilot (SPEC-10-espace-client.md §4.3 à §4.5). Fonctions pures, testées
 * (keys.logic.spec.ts).
 */
import type { LlmApiKey, LlmClientConfig, LlmKeyRequest, LlmWallet } from '../../../api/types';

/** Le plafond de clés actives par compte (llm.keys.max-active-per-account). */
export const MAX_ACTIVE_KEYS = 10;

const DAY = 86_400_000;

/** Une clé encore utilisable : ni révoquée, ni expirée. */
export function isActive(k: LlmApiKey, now: number): boolean {
  return !k.revokedAt && Date.parse(k.expiresAt ?? '') > now;
}

export function activeKeys(
  keys: readonly LlmApiKey[],
  now: number,
  kind?: 'PERSONAL' | 'DEVICE',
): LlmApiKey[] {
  return keys.filter((k) => isActive(k, now) && (!kind || k.kind === kind));
}

/**
 * « Je ne retrouve plus ma clé » : une nouvelle clé aux mêmes réglages (nom, budget, modèles, et la durée la plus
 * proche parmi 30, 90 et 365 jours).
 */
export function regenerateRequest(k: LlmApiKey): LlmKeyRequest {
  const days = (Date.parse(k.expiresAt ?? '') - Date.parse(k.createdAt ?? '')) / DAY;
  const choices = [30, 90, 365] as const;
  const expiresInDays = choices.reduce(
    (best, c) => (Math.abs(c - days) < Math.abs(best - days) ? c : best),
    90 as 30 | 90 | 365,
  );
  return {
    name: k.name ?? 'Clé',
    expiresInDays,
    monthlyBudgetMicroEur: k.monthlyBudgetMicroEur ?? null,
    allowedRoutes: k.allowedRoutes ?? null,
  };
}

/** Le bloc « Copier la configuration » pour Copilot (avec la clé seulement si elle vient d'être créée). */
export function copilotConfigText(config: LlmClientConfig | null, key: string | null): string {
  return [
    'Copilot → Model → Add Custom Model',
    'Provider : OpenAI Format (3rd party)',
    `Base URL : ${config?.baseUrl ?? 'https://api.alex-app.fr/llm/v1'}`,
    `Model name : ${config?.defaultModel ?? 'auto'}`,
    `API key : ${key ?? '(votre clé alx_…)'}`,
    'Puis « Verify », et choisissez ce modèle par défaut. Activez le streaming.',
  ].join('\n');
}

const LOT_SOURCES: Record<string, string> = {
  PURCHASE: 'Achat',
  ADMIN_GRANT: 'Offert par alex-app.fr',
  COMPENSATION: 'Geste commercial',
};

const MOVEMENTS: Record<string, string> = {
  GRANT: 'Crédit',
  CONSUME: 'Consommation',
  EXPIRE: 'Expiration',
  REFUND: 'Remboursement',
  DISPUTE_LOST: 'Litige',
  ADJUST: 'Ajustement',
};

export const lotSource = (s: string | null | undefined): string => LOT_SOURCES[s ?? ''] ?? s ?? '';
export const movementKind = (k: string | null | undefined): string => MOVEMENTS[k ?? ''] ?? k ?? '';

/** La prochaine expiration de crédits restants : le lot non vide qui expire le premier. */
export function nextExpiry(wallet: LlmWallet | null): { at: string; remaining: number } | null {
  const lots = (wallet?.lots ?? []).filter((l) => (l.remaining_micro_eur ?? 0) > 0 && l.expires_at);
  if (!lots.length) return null;
  const first = lots.reduce((a, b) => ((a.expires_at ?? '') <= (b.expires_at ?? '') ? a : b));
  return { at: first.expires_at!, remaining: first.remaining_micro_eur ?? 0 };
}

/** Euros saisis (« 12,50 ») → micro-euros ; vide → null ; invalide → NaN. */
export function eurosToMicros(raw: string): number | null {
  const t = raw.trim().replace(/\s/g, '').replace(',', '.');
  if (!t) return null;
  const v = Number(t);
  return Number.isFinite(v) && v >= 0 ? Math.round(v * 1_000_000) : Number.NaN;
}
