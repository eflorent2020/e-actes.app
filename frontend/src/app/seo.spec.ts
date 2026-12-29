import { describe, expect, it } from 'vitest';
import type { PrerenderRoute } from 'nitropack';

import { PRERENDER_ROUTES, ROUTES, SITE_URL } from './routes';
import { NOINDEX_ROUTES, canonicalHref, setCanonical, sitemapRoutes, sitemapXml } from './seo';

const HEAD = `<head><title>x</title><link rel="canonical" href="${SITE_URL}/"></head>`;

function fakeRoute(route: string, contents: string): PrerenderRoute {
  return { route, contents } as PrerenderRoute;
}

describe('canonicalHref', () => {
  it('garde le slash final pour l’accueil', () => {
    expect(canonicalHref('/')).toBe('https://www.alex-app.fr/');
  });

  it('colle la route à l’origine du site', () => {
    expect(canonicalHref('/securite')).toBe('https://www.alex-app.fr/securite');
    expect(canonicalHref('/ressources/apportez-votre-ia')).toBe(
      'https://www.alex-app.fr/ressources/apportez-votre-ia',
    );
  });
});

describe('setCanonical (postRenderingHook)', () => {
  it('réécrit la canonical gabarit vers l’URL de la route', async () => {
    const route = fakeRoute('/securite', HEAD);
    await setCanonical(route);
    expect(route.contents).toContain(`<link rel="canonical" href="${SITE_URL}/securite">`);
    expect(route.contents).not.toContain(`href="${SITE_URL}/"`);
  });

  it('insère une canonical quand le gabarit est absent', async () => {
    const route = fakeRoute('/installation', '<head><title>x</title></head>');
    await setCanonical(route);
    expect(route.contents).toContain(`<link rel="canonical" href="${SITE_URL}/installation">`);
  });

  it('retire la canonical sur /404 (noindex)', async () => {
    const route = fakeRoute('/404', HEAD);
    await setCanonical(route);
    expect(route.contents).not.toContain('canonical');
  });

  it('ne touche pas aux contenus non HTML', async () => {
    const route = fakeRoute('/sitemap.xml', '<?xml version="1.0"?><urlset/>');
    await setCanonical(route);
    expect(route.contents).toBe('<?xml version="1.0"?><urlset/>');
  });
});

describe('sitemap', () => {
  it('exclut toutes les pages noindex et la 404', () => {
    const routes = sitemapRoutes();
    for (const noindex of NOINDEX_ROUTES) expect(routes).not.toContain(noindex);
    expect(routes).not.toContain('/404');
  });

  it('couvre l’accueil, les pages produit et chaque guide', () => {
    const routes = sitemapRoutes();
    expect(routes).toContain('/');
    expect(routes).toContain(ROUTES.securite);
    expect(routes).toContain(ROUTES.facturation);
    expect(routes).toContain(ROUTES.licence);
    expect(routes).toContain(`${ROUTES.ressources}/apportez-votre-ia`);
    expect(routes.length).toBe(PRERENDER_ROUTES.length - NOINDEX_ROUTES.length);
  });

  it('ne liste que des routes pré-rendues', () => {
    for (const route of sitemapRoutes()) expect(PRERENDER_ROUTES).toContain(route);
  });

  it('produit un urlset avec un loc et un lastmod par route', () => {
    const routes = sitemapRoutes();
    const xml = sitemapXml(routes, '2026-12-26');
    expect(xml).toContain('<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">');
    expect(xml.match(/<loc>/g)?.length).toBe(routes.length);
    expect(xml.match(/<lastmod>2026-12-26<\/lastmod>/g)?.length).toBe(routes.length);
    expect(xml).toContain(`<loc>${SITE_URL}/</loc>`);
    expect(xml).not.toContain('/compte');
    expect(xml).not.toContain('/autoriser');
  });
});
