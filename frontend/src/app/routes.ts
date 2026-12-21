/**
 * Site routes, in a module without Angular: vite.config.ts imports it for the pre-render list and the
 * sitemap, pages import it for navigation. Add every new page here, otherwise it is not pre-rendered
 * (the static server answers 404).
 *
 *   /                    Accueil : la promesse, le workflow, les preuves
 *   /securite            Sécurité et secret professionnel : ce qui sort du poste, ce qui n'en sort jamais
 *   /assistant-ia        Le workflow assistant IA : ingénierie de contexte, anonymisation, garde-fous
 *   /fonctionnalites     La gestion du cabinet : dossiers, pièces, délais, audiences, courrier
 *   /fonctionnalites/facturation   Temps passé, facturation électronique, règlements
 *   /ressources          Guides (Markdown de src/content/ressources), un par fiche
 *   /demarrer            Prérequis et installation
 *   /mentions-legales /confidentialite
 *   /compte/connexion    Login (cookie de session, API same-origin /api)
 *   /compte              Mon compte : identité de facturation (raison sociale, adresse, SIREN, SIRET, TVA)
 *   /compte/inscription  Création de compte, confirmation par email
 *   /compte/mot-de-passe-oublie   Demande de lien de réinitialisation
 *   /compte/nouveau-mot-de-passe?token=…  La page du lien email (POST au clic uniquement)
 *   /compte/confirmer?token=…             La page du lien de confirmation (POST au clic)
 */

export const SITE_URL = 'https://www.e-actes.app';

export const ROUTES = {
  accueil: '/',
  securite: '/securite',
  assistant: '/assistant-ia',
  fonctionnalites: '/fonctionnalites',
  facturation: '/fonctionnalites/facturation',
  ressources: '/ressources',
  demarrer: '/demarrer',
  mentionsLegales: '/mentions-legales',
  confidentialite: '/confidentialite',
  compte: '/compte',
  connexion: '/compte/connexion',
  inscription: '/compte/inscription',
  motDePasseOublie: '/compte/mot-de-passe-oublie',
  nouveauMotDePasse: '/compte/nouveau-mot-de-passe',
  confirmer: '/compte/confirmer',
} as const;

/** Les ressources (`src/content/ressources/<slug>.md`) : une fiche pré-rendue par entrée. */
export const RESSOURCES = ['qu-est-ce-qu-obsidian', 'qu-est-ce-qu-un-serveur-mcp'] as const;

export const PRERENDER_ROUTES: string[] = [
  ...Object.values(ROUTES),
  ...RESSOURCES.map((slug) => `${ROUTES.ressources}/${slug}`),
  '/404',
];
