import { SITE_URL } from '../routes';

/** Frontmatter des fichiers `src/content/ressources/*.md`. */
export interface RessourceAttrs {
  title?: string;
  description?: string;
  slug?: string;
  categorie?: string;
  /** `Date` après lecture YAML, `string` si la valeur est entre guillemets. */
  date?: string | Date;
  lecture?: string;
  /** Ordre de lecture conseillé : 1 d'abord. */
  ordre?: number;
  /** Fiche contractuelle : pas de chapô, pas de temps de lecture, pas de boutons de navigation bas de page. */
  contrat?: boolean;
}

const MONTHS = [
  'janvier',
  'février',
  'mars',
  'avril',
  'mai',
  'juin',
  'juillet',
  'août',
  'septembre',
  'octobre',
  'novembre',
  'décembre',
];

/** `AAAA-MM-JJ`, que le YAML ait rendu un objet Date ou une chaîne. */
export function dateKey(value?: string | Date): string {
  if (value instanceof Date) return value.toISOString().slice(0, 10);
  return String(value ?? '').slice(0, 10);
}

/** « 21 décembre 2026 ». */
export function formatDate(value?: string | Date): string {
  const [year, month, day] = dateKey(value).split('-').map(Number);
  return year && month && day ? `${day} ${MONTHS[month - 1]} ${year}` : '';
}

/**
 * JSON-LD d'une fiche guide : Article + fil d'Ariane. Écrit dans la page pré-rendue
 * par la page [slug] (script data-guide-json-ld), pour les résultats enrichis Google.
 */
export function guideJsonLd(attrs: RessourceAttrs, slug: string): Record<string, unknown>[] {
  const url = `${SITE_URL}/ressources/${slug}`;
  const organization = { '@type': 'Organization', name: 'alex-app.fr', url: SITE_URL };
  return [
    {
      '@context': 'https://schema.org',
      '@type': 'Article',
      headline: attrs.title,
      description: attrs.description,
      datePublished: dateKey(attrs.date),
      inLanguage: 'fr',
      image: `${SITE_URL}/brand/og-image.jpg`,
      mainEntityOfPage: url,
      author: organization,
      publisher: {
        ...organization,
        logo: { '@type': 'ImageObject', url: `${SITE_URL}/brand/icon-512.png` },
      },
    },
    {
      '@context': 'https://schema.org',
      '@type': 'BreadcrumbList',
      itemListElement: [
        { '@type': 'ListItem', position: 1, name: 'Accueil', item: `${SITE_URL}/` },
        { '@type': 'ListItem', position: 2, name: 'Ressources', item: `${SITE_URL}/ressources` },
        { '@type': 'ListItem', position: 3, name: attrs.title, item: url },
      ],
    },
  ];
}

/** Ordre de lecture conseillé, puis du plus récent au plus ancien. */
export function byReadingOrder(
  a: { attributes: RessourceAttrs },
  b: { attributes: RessourceAttrs },
): number {
  const oa = a.attributes.ordre ?? Number.MAX_SAFE_INTEGER;
  const ob = b.attributes.ordre ?? Number.MAX_SAFE_INTEGER;
  return oa - ob || dateKey(b.attributes.date).localeCompare(dateKey(a.attributes.date));
}
