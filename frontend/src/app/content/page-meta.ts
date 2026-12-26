import type { MetaTag } from '@analogjs/router';

import { SITE_URL } from '../routes';

/**
 * Meta tags des pages publiques : description, Open Graph et Twitter.
 * Les tags globaux (og:type website, og:site_name, og:locale, og:image, twitter:card)
 * sont dans index.html ; les guides passent og:type à article via leur routeMeta.
 * Sans og:url/og:title par page, les partages des pages internes retombaient sur l'accueil.
 */
export function pageMeta(title: string, description: string, path: string): MetaTag[] {
  const url = `${SITE_URL}${path}`;
  return [
    { name: 'description', content: description },
    { property: 'og:title', content: title },
    { property: 'og:description', content: description },
    { property: 'og:url', content: url },
    { name: 'twitter:title', content: title },
    { name: 'twitter:description', content: description },
  ];
}
