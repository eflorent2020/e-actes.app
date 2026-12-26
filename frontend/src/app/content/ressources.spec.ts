import { describe, expect, it } from 'vitest';

import { guideJsonLd, type RessourceAttrs } from './ressources';

const attrs: RessourceAttrs = {
  title: 'Titre du guide',
  description: 'Description du guide.',
  date: new Date('2026-12-21T00:00:00Z'),
};

describe('guideJsonLd', () => {
  const [article, breadcrumb] = guideJsonLd(attrs, 'mon-guide');

  it('décrit un Article relié à l’URL du guide', () => {
    expect(article['@type']).toBe('Article');
    expect(article['headline']).toBe('Titre du guide');
    expect(article['mainEntityOfPage']).toBe('https://www.alex-app.fr/ressources/mon-guide');
    expect(article['inLanguage']).toBe('fr');
    const publisher = article['publisher'] as Record<string, unknown>;
    expect((publisher['logo'] as Record<string, unknown>)['url']).toBe(
      'https://www.alex-app.fr/brand/icon-512.png',
    );
  });

  it('datePublished au format ISO, que la date YAML soit Date ou string', () => {
    expect(article['datePublished']).toBe('2026-12-21');
    const [fromString] = guideJsonLd({ ...attrs, date: '2026-12-24' }, 'mon-guide');
    expect(fromString['datePublished']).toBe('2026-12-24');
  });

  it('fil d’Ariane Accueil > Ressources > guide', () => {
    expect(breadcrumb['@type']).toBe('BreadcrumbList');
    const items = breadcrumb['itemListElement'] as Record<string, unknown>[];
    expect(items).toHaveLength(3);
    expect(items.map((i) => i['position'])).toEqual([1, 2, 3]);
    expect(items[2]['item']).toBe('https://www.alex-app.fr/ressources/mon-guide');
    expect(items[0]['item']).toBe('https://www.alex-app.fr/');
  });
});
