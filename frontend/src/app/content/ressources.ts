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

/** Ordre de lecture conseillé, puis du plus récent au plus ancien. */
export function byReadingOrder(
  a: { attributes: RessourceAttrs },
  b: { attributes: RessourceAttrs },
): number {
  const oa = a.attributes.ordre ?? Number.MAX_SAFE_INTEGER;
  const ob = b.attributes.ordre ?? Number.MAX_SAFE_INTEGER;
  return oa - ob || dateKey(b.attributes.date).localeCompare(dateKey(a.attributes.date));
}
