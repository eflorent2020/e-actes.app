/**
 * Sitemap postbuild : dist/analog/public/sitemap.xml, le répertoire servi par Caddy
 * (Dockerfile). Lancé automatiquement par `npm run build` via le script `postbuild`.
 * Node >= 24 exécute ce fichier nativement (type stripping) ; les imports portent
 * l'extension .ts pour la même raison.
 */
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

import { sitemapRoutes, sitemapXml } from '../src/app/seo.ts';

const here = dirname(fileURLToPath(import.meta.url));
const target = join(here, '..', 'dist', 'analog', 'public', 'sitemap.xml');
const routes = sitemapRoutes();
const today = new Date().toISOString().split('T')[0];

mkdirSync(dirname(target), { recursive: true });
writeFileSync(target, sitemapXml(routes, today), 'utf8');
console.log(`Sitemap written to ${target} (${routes.length} URLs)`);
