/**
 * Adresses internes du site. Une même donnée peut porter une ancre
 * (`/fonctionnalites#mcp`) ou une requête (`/ressources?c=Guide`) : `routerLink`
 * n’interprète ni `#` ni `?` — ils finissent encodés dans le chemin
 * (`/fonctionnalites%23mcp`, page introuvable). Le fragment et les paramètres se
 * passent séparément, ce que fait ce découpage.
 */

export interface ParsedLink {
  /** Une URL complète pointe hors du site : elle se rend avec `href`. */
  external: boolean;
  route: string;
  fragment?: string;
  queryParams?: Record<string, string>;
}

export function parseLink(path: string): ParsedLink {
  if (/^https?:\/\//i.test(path)) return { external: true, route: path };

  const [beforeFragment, fragment] = path.split('#');
  const [route, search] = beforeFragment.split('?');
  const params = search ? Object.fromEntries(new URLSearchParams(search).entries()) : {};

  return {
    external: false,
    route: route || '/',
    fragment: fragment || undefined,
    queryParams: Object.keys(params).length ? params : undefined,
  };
}

/**
 * Mentions de marque et de produits en liens : « alex-app.fr » → accueil,
 * « mcp.alex-app.fr » → site MCP, « Obsidian » → site officiel français.
 * Le texte est d'abord échappé (rendu via [innerHTML], sanitizé par Angular) ; les hostnames
 * techniques (ocr.alex-app.fr, www.alex-app.fr) restent du texte : ce sont des adresses de
 * service, pas des mentions de marque. Les données JSON-LD/title ne passent pas par ici.
 */
export function linkifyBrand(text: string): string {
  const escaped = text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  const brandLinked = escaped.replace(/(mcp\.|ocr\.|www\.)?alex-app\.fr/g, (match, prefix?: string) => {
    if (prefix === 'mcp.') {
      return '<a href="https://mcp.alex-app.fr/" rel="noopener">mcp.alex-app.fr</a>';
    }
    if (prefix) return match;
    return '<a href="/">alex-app.fr</a>';
  });
  return brandLinked.replace(
    /\bObsidian\b/g,
    '<a href="https://obsidian.md/fr/" rel="noopener">Obsidian</a>',
  );
}
