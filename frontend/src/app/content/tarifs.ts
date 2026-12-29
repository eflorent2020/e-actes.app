import type { PublicProduct } from '../api/types';

/**
 * Copie du catalogue public (GET /billing/catalog de production, 29/12/2026) : `/tarifs` est pré-rendue avec elle,
 * puis rafraîchie au chargement : prix et contenu des offres (`features`) viennent de la base, par l'API ; cette
 * copie ne sert qu'à la page pré-rendue (moteurs de recherche, premier affichage). Les identifiants de prix diffèrent
 * d'un environnement à l'autre : on ne s'en sert jamais pour payer (le parcours relit les produits du compte).
 * À mettre à jour quand le catalogue change.
 */
export const CATALOG_SNAPSHOT: PublicProduct[] = [
  {
    code: 'cabinet-byok',
    displayName: 'Cabinet — sans IA (votre propre clé)',
    description: 'OCR, MCP et sauvegarde chiffrée (10 Go).',
    features: [
      'Lecture des pièces scannées (OCR)',
      'Outils juridiques de l’assistant (MCP)',
      'Sauvegarde chiffrée de bout en bout, 10 Go',
      'Assistant IA avec votre propre clé (Anthropic, OpenAI…)',
    ],
    kind: 'SUBSCRIPTION',
    family: 'BASE',
    tier: 1,
    prices: [
      {
        id: '',
        amountHtCents: 1900,
        vatCents: 380,
        amountTtcCents: 2280,
        currency: 'EUR',
        billingInterval: 'MONTH',
        trialDays: 30,
      },
    ],
  },
  {
    code: 'cabinet-ia-essentiel',
    displayName: 'Cabinet — IA Essentiel',
    description: 'OCR, MCP, sauvegarde (10 Go) et 20 € de crédits IA par mois.',
    features: [
      'Tout l’offre sans IA',
      '20 € de crédits IA inclus chaque mois',
      'Modèles Mistral AI hébergés dans l’Union européenne',
      'Sans compte chez un fournisseur d’IA',
    ],
    kind: 'SUBSCRIPTION',
    family: 'BASE',
    tier: 2,
    prices: [
      {
        id: '',
        amountHtCents: 4900,
        vatCents: 980,
        amountTtcCents: 5880,
        currency: 'EUR',
        billingInterval: 'MONTH',
        trialDays: 30,
      },
    ],
  },
  {
    code: 'credits-ia-50',
    displayName: 'Crédits IA — recharge 50 €',
    description: '50 € de crédits IA, valables 12 mois.',
    features: [],
    kind: 'ONE_OFF',
    family: 'LLM_CREDITS',
    tier: 1,
    prices: [
      {
        id: '',
        amountHtCents: 5000,
        vatCents: 1000,
        amountTtcCents: 6000,
        currency: 'EUR',
        billingInterval: 'NONE',
        trialDays: 0,
      },
    ],
  },
];

/**
 * Les offres d'abonnement en données structurées (schema.org Offer) : accueil (SoftwareApplication) et /tarifs.
 * Prix HT par mois, la TVA en sus (clientèle professionnelle) ; l'essai gratuit en description.
 */
export function offersJsonLd(catalog: readonly PublicProduct[]): Record<string, unknown>[] {
  return catalog
    .filter((p) => p.kind === 'SUBSCRIPTION' && p.family === 'BASE')
    .flatMap((p) => {
      const price = p.prices?.find((x) => x.billingInterval === 'MONTH');
      if (!price) return [];
      return [
        {
          '@type': 'Offer',
          name: p.displayName,
          description: price.trialDays
            ? `${(p.features ?? []).join(', ')}. ${price.trialDays} jours d’essai gratuit.`
            : (p.features ?? []).join(', '),
          url: 'https://www.alex-app.fr/tarifs',
          price: ((price.amountHtCents ?? 0) / 100).toFixed(2),
          priceCurrency: 'EUR',
          priceSpecification: {
            '@type': 'UnitPriceSpecification',
            price: ((price.amountHtCents ?? 0) / 100).toFixed(2),
            priceCurrency: 'EUR',
            valueAddedTaxIncluded: false,
            billingDuration: 'P1M',
            unitText: 'mois',
          },
          eligibleCustomerType: 'https://schema.org/Business',
          availability: 'https://schema.org/InStock',
        },
      ];
    });
}
