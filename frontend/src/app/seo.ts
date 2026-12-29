/**
 * SEO au build (sans Angular) : canonical par route pré-rendue et sitemap.
 *
 * - `setCanonical` est un `postRenderingHooks` d'Analog (hook Nitro `prerender:generate`) :
 *   il réécrit la canonical statique d'index.html vers l'URL de la route rendue. Sans lui,
 *   toutes les pages pointent vers l'accueil et Google les traite comme des doublons.
 * - `sitemapXml` alimente scripts/generate-sitemap.ts (postbuild) : seules les routes
 *   indexables y figurent, pas les pages noindex (compte, consentement) ni /404.
 *
 * Les imports portent l'extension .ts pour que Node (postbuild) puisse lire ce module
 * nativement, comme vite.config.ts le fait déjà pour routes.ts.
 */
import type { PrerenderRoute } from 'nitropack';

import { PRERENDER_ROUTES, ROUTES, SITE_URL } from './routes.ts';

/** Espaces connectés : toute page sous ces préfixes est `noindex` (SPEC-00-socle.md §2.2, §2.3). */
const PRIVATE_PREFIXES = ['/compte', '/admin'];

const isPrivate = (route: string) =>
  PRIVATE_PREFIXES.some((prefix) => route === prefix || route.startsWith(prefix + '/'));

/** Pages servies avec `robots: noindex` (ou page d'erreur) : absentes du sitemap. */
export const NOINDEX_ROUTES: readonly string[] = [
  '/404',
  ROUTES.autoriser,
  ...PRERENDER_ROUTES.filter(isPrivate),
];

export function canonicalHref(route: string): string {
  return `${SITE_URL}${route}`;
}

const CANONICAL_TAG = /<link\s+rel="canonical"\s+href="[^"]*"\s*\/?>/;

/**
 * postRenderingHook Analog : une canonical par page pré-rendue. La balise statique
 * d'index.html sert de gabarit ; elle est retirée sur /404 (noindex).
 */
export async function setCanonical(route: PrerenderRoute): Promise<void> {
  const html = route.contents;
  if (!html || !html.includes('</head>')) return;
  if (route.route === '/404') {
    route.contents = html.replace(CANONICAL_TAG, '');
    return;
  }
  const tag = `<link rel="canonical" href="${canonicalHref(route.route)}">`;
  route.contents = CANONICAL_TAG.test(html)
    ? html.replace(CANONICAL_TAG, tag)
    : html.replace('</head>', `  ${tag}\n</head>`);
}

/** Routes pré-rendues qui méritent l'indexation : tout sauf les pages noindex. */
export function sitemapRoutes(): string[] {
  return PRERENDER_ROUTES.filter((route) => !NOINDEX_ROUTES.includes(route));
}

function escapeXml(value: string): string {
  return value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

/**
 * XML du sitemap : une URL par route indexable. Sans lastmod : le site est construit sans l'historique git, la date du
 * build ferait croire que tout change à chaque version (Google ignore un lastmod peu fiable) ; changefreq et priority
 * sont ignorés par Google.
 */
export function sitemapXml(routes: readonly string[]): string {
  const urls = routes
    .map((route) => `  <url>\n    <loc>${escapeXml(canonicalHref(route))}</loc>\n  </url>`)
    .join('\n');
  return `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${urls}\n</urlset>\n`;
}
