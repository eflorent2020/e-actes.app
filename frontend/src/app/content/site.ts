import { ROUTES } from '../routes';

/**
 * La marque, les liens, les coordonnées. Les affirmations du site suivent le README du plugin
 * (https://github.com/eflorent2020/e-actes-obsidian-plugin) : toute promesse ajoutée ici doit y être vraie.
 */
export const SITE = {
  name: 'e-actes.app',
  domain: 'www.e-actes.app',
  baseline: 'Le cabinet dans Obsidian. L’IA, sans lever le secret.',
  description:
    'Un plugin Obsidian pour cabinets d’avocats : dossiers, pièces, délais et audiences en fichiers Markdown sur votre disque, et un assistant IA qui ne travaille que sur des copies anonymisées.',
} as const;

export const LINKS = {
  release: 'https://github.com/eflorent2020/e-actes-obsidian-plugin/releases/latest',
  /** Coffre de départ (e-actes.app, Templater et Claudian déjà installés), construit à chaque release. */
  starterVault:
    'https://github.com/eflorent2020/e-actes-obsidian-plugin/releases/latest/download/e-actes-coffre.zip',
  install: 'https://github.com/eflorent2020/e-actes-obsidian-plugin/blob/main/INSTALL.md',
  obsidianDownload: 'https://obsidian.md/download',
  claudeCode: 'https://code.claude.com/docs/en/setup',
  claudePricing: 'https://claude.com/pricing',
  code: 'https://github.com/eflorent2020/e-actes-obsidian-plugin',
  obsidian: 'https://obsidian.md',
  claudian: 'https://github.com/YishenTu/claudian',
  stella: 'https://github.com/stella/anonymize',
  mcp: 'https://mcp.e-actes.app',
  mail: {
    contact: 'contact@e-actes.app',
    privacy: 'dpo@e-actes.app',
  },
} as const;

/**
 * Éditeur et hébergeur (article 6 III de la LCEN), les mêmes que pour mcp.e-actes.app.
 */
export const EDITOR = {
  name: 'Maître Isabelle Rostaing-Tayard',
  profession: 'avocat au Barreau de Lyon (toque 1919), exerçant à titre individuel',
  address: '123 rue Garibaldi, 69006 Lyon',
  email: 'contact@e-actes.app',
  siren: '529 672 735',
  vat: 'FR 10 529 672 735',
  director: 'Isabelle Rostaing-Tayard',
} as const;

export const HOST = {
  name: 'Scaleway SAS',
  form: 'société par actions simplifiée',
  capital: '142 050,00 €',
  address: '8, rue de la Ville-l’Évêque, 75008 Paris, France',
} as const;

export const NAV = [
  { label: 'Sécurité', path: ROUTES.securite },
  { label: 'Assistant\u00A0IA', path: ROUTES.assistant },
  { label: 'Fonctionnalités', path: ROUTES.fonctionnalites },
  { label: 'Ressources', path: ROUTES.ressources },
  { label: 'Démarrer', path: ROUTES.demarrer },
] as const;

export const FOOTER_COLUMNS = [
  {
    title: 'Produit',
    links: [
      { label: 'Sécurité et secret', path: ROUTES.securite },
      { label: 'Workflow assistant IA', path: ROUTES.assistant },
      { label: 'Fonctionnalités', path: ROUTES.fonctionnalites },
      { label: 'Pièces et bordereaux', path: `${ROUTES.fonctionnalites}#pieces` },
      { label: 'Modèles, Word et PDF', path: `${ROUTES.fonctionnalites}#modeles` },
      { label: 'Temps et facturation', path: ROUTES.facturation },
      { label: 'Démarrer', path: ROUTES.demarrer },
      { label: 'Ressources', path: ROUTES.ressources },
    ],
  },
  {
    title: 'Confiance',
    links: [
      { label: 'Ce qui sort du poste', path: `${ROUTES.securite}#sorties` },
      { label: 'Anonymisation', path: `${ROUTES.assistant}#anonymisation` },
      { label: 'Code source (GPL-3.0)', path: LINKS.code, external: true },
    ],
  },
  {
    title: 'Écosystème',
    links: [
      { label: 'Serveur MCP du droit', path: LINKS.mcp, external: true },
      { label: 'Obsidian', path: LINKS.obsidian, external: true },
      { label: 'Claudian', path: LINKS.claudian, external: true },
    ],
  },
] as const;
