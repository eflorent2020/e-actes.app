import { describe, expect, it } from 'vitest';
import type { MetaTag } from '@analogjs/router';

import { pageMeta } from './page-meta';

function content(tags: MetaTag[], key: 'name' | 'property', value: string): string | undefined {
  const tag = tags.find((t) => key in t && (t as Record<string, unknown>)[key] === value);
  return tag && 'content' in tag ? (tag.content as string) : undefined;
}

describe('pageMeta', () => {
  const tags = pageMeta('Sécurité · alex-app.fr', 'La sécurité expliquée.', '/securite');

  it('porte la description de la page', () => {
    expect(content(tags, 'name', 'description')).toBe('La sécurité expliquée.');
  });

  it('og:url est absolue et propre à la page', () => {
    expect(content(tags, 'property', 'og:url')).toBe('https://www.alex-app.fr/securite');
  });

  it('og:title et twitter:title reprennent le title', () => {
    expect(content(tags, 'property', 'og:title')).toBe('Sécurité · alex-app.fr');
    expect(content(tags, 'name', 'twitter:title')).toBe('Sécurité · alex-app.fr');
  });

  it('og:description et twitter:description reprennent la description', () => {
    expect(content(tags, 'property', 'og:description')).toBe('La sécurité expliquée.');
    expect(content(tags, 'name', 'twitter:description')).toBe('La sécurité expliquée.');
  });

  it('produit exactement les six tags attendus', () => {
    expect(tags).toHaveLength(6);
  });
});
