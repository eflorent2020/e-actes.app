/**
 * « Tester ma configuration » (SPEC-10-espace-client.md §4.5) : la clé `alx_…` collée par l'avocat est essayée sur
 * le routeur (`/api/llm/v1/models`, `/api/llm/v1/usage`), comme le ferait Copilot. Appel direct en `fetch`, sans
 * cookie de session ni intercepteur : la clé seule fait foi ; elle n'est ni stockée ni envoyée ailleurs.
 */

export type KeyCheck =
  | { ok: true; models: number; remainingMicroEur: number | null }
  | {
      ok: false;
      reason: 'invalid' | 'no-access' | 'closed' | 'network' | 'other';
      message: string;
    };

/** Fonction pure, testée : ce que veut dire une réponse en erreur du routeur (format OpenAI, pas RFC 9457). */
export function keyFailure(status: number, body: unknown): KeyCheck & { ok: false } {
  const error =
    body && typeof body === 'object' ? (body as { error?: { code?: string } }).error : undefined;
  const code = error?.code ?? '';
  if (status === 401 || code === 'invalid_api_key') {
    return {
      ok: false,
      reason: 'invalid',
      message: 'Clé refusée : révoquée, expirée ou mal copiée.',
    };
  }
  if (status === 403) {
    return {
      ok: false,
      reason: 'no-access',
      message: 'Clé valide, mais votre compte n’a plus accès à l’assistant IA (offre ou crédits).',
    };
  }
  if (status === 503) {
    return { ok: false, reason: 'closed', message: 'L’assistant IA n’est pas encore ouvert.' };
  }
  return {
    ok: false,
    reason: 'other',
    message: 'Le test n’a pas abouti. Réessayez dans un instant.',
  };
}

async function call(path: string, key: string): Promise<Response> {
  return fetch(`/api/llm/v1/${path}`, {
    headers: { Authorization: `Bearer ${key}` },
    credentials: 'omit',
    cache: 'no-store',
  });
}

/** Essaie la clé : modèles visibles, puis crédits restants (facultatif : un échec n'invalide pas la clé). */
export async function checkKey(key: string): Promise<KeyCheck> {
  try {
    const models = await call('models', key.trim());
    if (!models.ok) return keyFailure(models.status, await models.json().catch(() => null));
    const list = (await models.json()) as { data?: unknown[] };
    const usage = await call('usage', key.trim()).catch(() => null);
    const remaining = usage?.ok
      ? (((await usage.json()) as { remaining_micro_eur?: number }).remaining_micro_eur ?? null)
      : null;
    return { ok: true, models: list.data?.length ?? 0, remainingMicroEur: remaining };
  } catch {
    return { ok: false, reason: 'network', message: 'Impossible de joindre le serveur.' };
  }
}
