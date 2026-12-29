// The accessibility the site declares (/accessibilite: WCAG 2.2 AA aimed at), checked on production after each
// release: every page of the sitemap and the account's sign-in pages, on a computer and a phone, with axe-core.
// No account is created (the logged-in pages are checked before release, on the built site).
import assert from 'node:assert/strict';

import AxeBuilder from '@axe-core/playwright';

const BASE = process.env.ACCEPTANCE_BASE_URL ?? 'https://www.alex-app.fr';
const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];
const ACCOUNT = ['/compte/connexion', '/compte/inscription', '/compte/mot-de-passe-oublie'];

Feature('Accessibilité (WCAG 2.2 AA, axe-core)');

Scenario(
  'toutes les pages publiques et les pages d’accès au compte, ordinateur et téléphone',
  async ({ I }) => {
    const sitemap = await (await fetch(`${BASE}/sitemap.xml`)).text();
    const pages = [...sitemap.matchAll(/<loc>[^<]*?alex-app\.fr([^<]*)<\/loc>/g)].map(
      (m) => m[1] || '/',
    );
    assert.ok(pages.length > 10, `the sitemap lists the pages (${pages.length})`);
    const found = await I.usePlaywrightTo('audit', async ({ browser }) => {
      const out = [];
      for (const viewport of [
        { width: 1280, height: 900 },
        { width: 390, height: 844 },
      ]) {
        const context = await browser.newContext({ viewport });
        for (const path of [...pages, ...ACCOUNT]) {
          const page = await context.newPage();
          await page.goto(BASE + path, { waitUntil: 'networkidle' });
          const result = await new AxeBuilder({ page }).withTags(TAGS).analyze();
          for (const v of result.violations) {
            out.push(
              `${viewport.width}px ${path}: ${v.id} (${v.nodes.map((n) => n.target.join(' ')).join(', ')})`,
            );
          }
          await page.close();
        }
        await context.close();
      }
      return out;
    });
    assert.deepEqual(found, [], found.join('\n'));
  },
);
