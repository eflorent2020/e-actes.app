/**
 * Budget JS initial (SPEC-00-socle.md §8) : le JavaScript chargé d'emblée par une page de l'espace client, et par
 * l'accueil, ne dépasse pas 150 ko compressés (gzip). Lancé après `npm run build` (CI, job frontend).
 *
 *   node scripts/check-budget.ts
 */
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { gzipSync } from 'node:zlib';

const ROOT = join(import.meta.dirname, '..', 'dist', 'analog', 'public');
const BUDGET = 150 * 1024;
const PAGES = [
  'index.html',
  'compte/index.html',
  'compte/profil/index.html',
  'compte/connexion/index.html',
];

/** Les scripts et préchargements de modules d'une page pré-rendue. */
function initialScripts(html: string): string[] {
  const urls = [...html.matchAll(/(?:src|href)="\/([^"]+\.js)"/g)].map((m) => m[1]);
  return [...new Set(urls)];
}

let failed = false;
for (const page of PAGES) {
  const html = readFileSync(join(ROOT, page), 'utf8');
  const bytes = initialScripts(html).reduce(
    (sum, file) => sum + gzipSync(readFileSync(join(ROOT, file))).length,
    0,
  );
  const ok = bytes <= BUDGET;
  failed ||= !ok;
  console.log(
    `${ok ? 'ok ' : 'KO '} ${page.padEnd(28)} ${(bytes / 1024).toFixed(1)} ko / ${BUDGET / 1024} ko`,
  );
  if (
    /uPlot|u-legend/.test(
      initialScripts(html)
        .map((f) => readFileSync(join(ROOT, f), 'utf8'))
        .join(''),
    )
  ) {
    console.log(`KO  ${page} charge uPlot (réservé à /admin)`);
    failed = true;
  }
}
if (failed) process.exit(1);
