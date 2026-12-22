import type { AuthorizationRequest } from './api';

/**
 * L'écran de consentement de l'app de bureau (/autoriser, DESIGN.md §1) : lecture de la demande dans
 * l'URL et libellés des services. Le contrôle complet est fait par l'API (POST /api/oauth/authorize/check).
 */

/** Ce qu'il faut de l'URL : une valeur, ou toutes les valeurs d'un paramètre répété (`resource`). */
export interface QueryParams {
  get(name: string): string | null;
  getAll(name: string): string[];
}

const REQUIRED = [
  'response_type',
  'client_id',
  'redirect_uri',
  'code_challenge',
  'code_challenge_method',
  'state',
  'dpop_jkt',
] as const;

/** La demande d'autorisation de l'URL, ou null s'il manque un paramètre (lien tronqué, page ouverte à la main). */
export function authorizationRequestOf(params: QueryParams): AuthorizationRequest | null {
  const values: Record<string, string> = {};
  for (const name of REQUIRED) {
    const value = params.get(name);
    if (!value) return null;
    values[name] = value;
  }
  const resource = params.getAll('resource').filter(Boolean);
  if (resource.length === 0) return null;
  const scope = params.get('scope');
  return {
    ...(values as Omit<AuthorizationRequest, 'resource' | 'scope'>),
    resource,
    ...(scope ? { scope } : {}),
  };
}

/** Les services d'e-actes.app, par ressource (audience des jetons). */
const RESOURCE_LABELS: Record<string, { title: string; detail: string }> = {
  'https://ocr.e-actes.app': {
    title: 'Reconnaissance de texte (OCR)',
    detail: 'les documents que vous choisissez de numériser, et eux seulement',
  },
  'https://mcp.e-actes.app': {
    title: 'Outils juridiques pour l’assistant',
    detail:
      'Légifrance et Judilibre : des références et des questions de droit, jamais le contenu d’un dossier',
  },
};

export function resourceLabel(uri: string): { title: string; detail: string } {
  return RESOURCE_LABELS[uri] ?? { title: uri, detail: '' };
}
