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
] as const;

/**
 * La demande d'autorisation de l'URL, ou null s'il manque un paramètre (lien tronqué, page ouverte à la main).
 * `resource` et `dpop_jkt` sont facultatifs : un assistant MCP (client `alex-assistant`, ex. Claude Code) n'en envoie pas forcément ;
 * l'API exige `dpop_jkt` de l'app de bureau et choisit la ressource par défaut du client.
 */
export function authorizationRequestOf(params: QueryParams): AuthorizationRequest | null {
  const values: Record<string, string> = {};
  for (const name of REQUIRED) {
    const value = params.get(name);
    if (!value) return null;
    values[name] = value;
  }
  const resource = params.getAll('resource').filter(Boolean);
  const scope = params.get('scope');
  const jkt = params.get('dpop_jkt');
  return {
    ...(values as Omit<AuthorizationRequest, 'resource' | 'scope' | 'dpop_jkt'>),
    ...(resource.length ? { resource } : {}),
    ...(scope ? { scope } : {}),
    ...(jkt ? { dpop_jkt: jkt } : {}),
  };
}

/** Longueur maximale d'un nom d'appareil (API : deviceName ≤ 64). */
export const DEVICE_NAME_MAX = 64;

/** Le système d'après le navigateur (repli du nom d'appareil). */
export function systemOf(userAgent: string): string {
  if (/iPhone|iPad|iPod/.test(userAgent)) return 'iOS';
  if (/Android/.test(userAgent)) return 'Android';
  if (/Windows/.test(userAgent)) return 'Windows';
  if (/Macintosh|Mac OS X/.test(userAgent)) return 'macOS';
  if (/CrOS/.test(userAgent)) return 'ChromeOS';
  if (/Linux/.test(userAgent)) return 'Linux';
  return '';
}

/**
 * Le nom d'appareil proposé : celui que l'app de bureau suggère (`device_hint`, « coffre — poste »),
 * nettoyé et tronqué, sinon « Obsidian — <système> » (« Assistant IA — <système> » pour un assistant MCP). Modifiable.
 */
export function defaultDeviceName(params: QueryParams, userAgent: string): string {
  const hint = (params.get('device_hint') ?? '')
    .replace(/[\u0000-\u001f\u007f]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (hint) return hint.length > DEVICE_NAME_MAX ? hint.slice(0, DEVICE_NAME_MAX) : hint;
  // un assistant MCP (Claudian, Claude Code…) n'envoie pas de nom
  const app = params.get('client_id') === 'alex-assistant' ? 'Assistant IA' : 'Obsidian';
  const system = systemOf(userAgent);
  return system ? `${app} — ${system}` : app;
}

/** Les services d'alex-app.fr, par ressource (audience des jetons). */
const RESOURCE_LABELS: Record<string, { title: string; detail: string }> = {
  'https://ocr.alex-app.fr': {
    title: 'Reconnaissance de texte (OCR)',
    detail: 'les documents que vous choisissez de numériser, et eux seulement',
  },
  'https://mcp.alex-app.fr': {
    title: 'Outils juridiques pour l’assistant',
    detail:
      'Légifrance et Judilibre : des références et des questions de droit, jamais le contenu d’un dossier',
  },
  'https://api.alex-app.fr/backup': {
    title: 'Sauvegarde chiffrée du coffre',
    detail:
      'vos fichiers sont chiffrés sur ce poste avant d’être envoyés : alex-app.fr ne peut pas les lire',
  },
  'https://api.alex-app.fr/account': {
    title: 'Identité de facturation du compte',
    detail:
      'le poste met à jour votre identité de facturation (raison sociale, adresse, SIREN, SIRET, TVA) depuis ses réglages',
  },  'https://api.alex-app.fr/llm': {
    title: 'Assistant IA d’alex-app.fr',
    detail:
      'le poste crée sa propre clé pour l’assistant IA de votre abonnement ; elle est révoquée avec le poste',
  },
};

export function resourceLabel(uri: string): { title: string; detail: string } {
  return RESOURCE_LABELS[uri] ?? { title: uri, detail: '' };
}
