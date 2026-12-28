import AxeBuilder from '@axe-core/playwright';
import { type Page, expect } from '@playwright/test';

/**
 * Aucune violation grave ou critique (WCAG 2.2 A / AA) dans le contenu de la page (SPEC-00-socle.md §8). Limité à
 * `main` : l'en-tête et le pied du site, antérieurs au lot, ont leurs propres défauts (libellés des badges et du
 * menu du compte, relevés dans la PR) à traiter à part.
 */
export async function expectAccessible(page: Page): Promise<void> {
  const result = await new AxeBuilder({ page })
    .include('main')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  const serious = result.violations.filter(
    (v) => v.impact === 'serious' || v.impact === 'critical',
  );
  expect(
    serious.map(
      (v) => `${v.id} : ${v.help} (${v.nodes.map((n) => n.target.join(' ')).join(', ')})`,
    ),
    page.url(),
  ).toEqual([]);
}
