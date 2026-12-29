import { ROUTES } from '../routes';

/**
 * La marque, les liens, les coordonnées. Les affirmations du site suivent le README du plugin
 * (https://github.com/eflorent2020/e-actes-obsidian-plugin) : toute promesse ajoutée ici doit y être vraie.
 */
export const SITE = {
  name: 'alex-app.fr',
  domain: 'www.alex-app.fr',
  baseline: 'Le cabinet dans Obsidian. L’IA, sans lever le secret.',
  description:
    'Un plugin Obsidian pour cabinets d’avocats : dossiers, pièces, délais et audiences en fichiers Markdown sur votre disque, et un assistant IA qui ne travaille que sur des copies anonymisées.',
} as const;

export const LINKS = {
  release: 'https://github.com/eflorent2020/e-actes-obsidian-plugin/releases/latest',
  /** Coffre de départ (alex-app.fr, Templater et Copilot, l’interface de l’assistant IA, déjà installés), construit à chaque release. */
  starterVault:
    'https://github.com/eflorent2020/e-actes-obsidian-plugin/releases/latest/download/alex-coffre.zip',
  /** Le même coffre avec Accessibility Enhancer (clavier, lecteurs d'écran). */
  starterVaultAccessible:
    'https://github.com/eflorent2020/e-actes-obsidian-plugin/releases/latest/download/alex-coffre-accessible.zip',
  obsidianDownload: 'https://obsidian.md/download',
  claudeCode: 'https://code.claude.com/docs/en/setup',
  mistralConsole: 'https://console.mistral.ai',
  code: 'https://github.com/eflorent2020/e-actes-obsidian-plugin',
  obsidian: 'https://obsidian.md',
  copilot: 'https://github.com/logancyang/obsidian-copilot',
  stella: 'https://github.com/stella/anonymize',
  mcp: 'https://mcp.alex-app.fr',
  mail: {
    contact: 'contact@alex-app.fr',
    privacy: 'dpo@alex-app.fr',
  },
} as const;

/**
 * Version des conditions générales d'utilisation et de vente en vigueur : le `version` du frontmatter de
 * src/content/conditions-generales.md, envoyé avec chaque achat (l'API refuse une autre version).
 */
export const TERMS_VERSION = '2027-01-01';

/**
 * Éditeur et hébergeur (article 6 III de la LCEN), les mêmes que pour mcp.alex-app.fr.
 */
export const EDITOR = {
  name: 'Maître Isabelle Rostaing-Tayard',
  /** Mention obligatoire de l'entrepreneur individuel (article R. 526-26 du Code de commerce). */
  status: 'Entrepreneur individuel (EI)',
  tradeName: 'alex-app.fr',
  profession: 'avocat au Barreau de Lyon (toque 1919), exerçant à titre individuel',
  address: '123 rue Garibaldi, 69006 Lyon',
  email: 'contact@alex-app.fr',
  phone: '04 78 38 07 38',
  phoneHref: 'tel:+33478380738',
  bar: 'Ordre des avocats du Barreau de Lyon, 176 rue de Créqui, 69003 Lyon',
  siren: '529 672 735',
  siret: '529 672 735 00030',
  vat: 'FR 10 529 672 735',
  director: 'Isabelle Rostaing-Tayard',
} as const;

export const HOST = {
  name: 'Scaleway SAS',
  form: 'société par actions simplifiée',
  capital: '142 050,00 €',
  address: '8, rue de la Ville-l’Évêque, 75008 Paris, France',
} as const;

/**
 * Les garanties de l'hébergeur, affichées dans le pied de page. Ce sont celles de Scaleway, pas
 * celles du service : le libellé le dit. Logos servis par le site (aucun CDN tiers), chacun lié à
 * sa preuve sur le Trust Center de Scaleway. SecNumCloud n'est pas obtenu : le logo officiel est
 * affiché avec une étiquette « en cours » bien visible (décision du mainteneur).
 */
const TRUST = 'https://security.scaleway.com/';
export const HOST_TRUST = {
  center: TRUST,
  /** Notre accord de traitement : il renvoie lui-même au DPA de Scaleway. */
  dpa: `${ROUTES.ressources}/accord-de-traitement-des-donnees`,
  badges: [
    {
      label: 'RGPD',
      detail: 'Règlement (UE) 2016/679',
      pending: false,
      src: '/hebergement/gdpr.svg',
      width: 79,
      height: 100,
      href: `${TRUST}?itemUid=45220873-6e51-4dbb-b1b1-37d66ee9ef95&source=click`,
    },
    {
      label: 'ISO/IEC 27001',
      detail: 'Sécurité de l’information',
      pending: false,
      src: '/hebergement/iso.png',
      width: 128,
      height: 128,
      href: `${TRUST}?itemUid=1fed9faa-4a87-427c-9a95-96b4d6bf66b7&source=click`,
    },
    {
      label: 'HDS',
      detail: 'Données de santé',
      pending: false,
      src: '/hebergement/hds_france.png',
      width: 128,
      height: 128,
      href: `${TRUST}?itemUid=6ed037bc-4346-4495-9926-ea21b4c194f7&source=click`,
    },
    {
      label: 'SecNumCloud',
      detail: 'Qualification ANSSI en cours',
      pending: true,
      src: '/hebergement/secnumcloud.png',
      width: 256,
      height: 124,
      href: `${TRUST}?itemUid=4e7b2935-9412-42e1-a523-fe4f3eb9db3a&source=click`,
    },
  ],
} as const;

export const NAV = [
  { label: 'Sécurité', path: ROUTES.securite },
  { label: 'Assistant\u00A0IA', path: ROUTES.assistant },
  { label: 'Fonctionnalités', path: ROUTES.fonctionnalites },
  { label: 'Ressources', path: ROUTES.ressources },
  { label: 'Tarifs', path: ROUTES.tarifs },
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
      { label: 'Tarifs', path: ROUTES.tarifs },
      { label: 'Installation', path: ROUTES.installation },
      { label: 'Ressources', path: ROUTES.ressources },
    ],
  },
  {
    title: 'Confiance',
    links: [
      { label: 'Ce qui sort du poste', path: `${ROUTES.securite}#sorties` },
      { label: 'Anonymisation', path: `${ROUTES.assistant}#anonymisation` },
      { label: 'Accord de traitement (DPA)', path: `${ROUTES.ressources}/accord-de-traitement-des-donnees` },
      { label: 'Code source (GPL-3.0)', path: LINKS.code, external: true },
    ],
  },
  {
    title: 'Écosystème',
    links: [
      { label: 'Serveur MCP du droit', path: LINKS.mcp, external: true },
      { label: 'Obsidian', path: LINKS.obsidian, external: true },
      { label: 'Copilot', path: LINKS.copilot, external: true },
    ],
  },
] as const;
