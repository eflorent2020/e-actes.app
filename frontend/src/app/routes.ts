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
 *   /licence             Licence GPLv3 du code source : texte intégral + LICENSE.md téléchargeable
 *   /mentions-legales /confidentialite
 *   /compte/connexion    Login (cookie de session, API same-origin /api)
 *   /compte              Mon compte, vue d'ensemble (gabarit pages/compte/(espace).page.ts : session requise)
 *   /compte/profil       Identité de facturation (raison sociale, adresse, SIREN, SIRET, TVA) ; ?retour=
 *   /compte/appareils    Apps de bureau reliées (ancien /compte#appareils, redirigé côté client)
 *   /compte/sauvegardes  Sauvegarde chiffrée (ancien /compte#sauvegardes)
 *   /compte/inscription  Création de compte, confirmation par email
 *   /compte/mot-de-passe-oublie   Demande de lien de réinitialisation
 *   /compte/nouveau-mot-de-passe?token=…  La page du lien email (POST au clic uniquement)
 *   /compte/confirmer?token=…             La page du lien de confirmation (POST au clic)
 *   /autoriser?…         Consentement de l'app de bureau (OAuth, DESIGN.md §1) ; connexion d'abord si besoin
 */

export const SITE_URL = 'https://www.alex-app.fr';

export const ROUTES = {
  accueil: '/',
  securite: '/securite',
  assistant: '/assistant-ia',
  fonctionnalites: '/fonctionnalites',
  facturation: '/fonctionnalites/facturation',
  ressources: '/ressources',
  demarrer: '/demarrer',
  licence: '/licence',
  mentionsLegales: '/mentions-legales',
  confidentialite: '/confidentialite',
  compte: '/compte',
  compteProfil: '/compte/profil',
  compteAppareils: '/compte/appareils',
  compteSauvegardes: '/compte/sauvegardes',
  connexion: '/compte/connexion',
  inscription: '/compte/inscription',
  motDePasseOublie: '/compte/mot-de-passe-oublie',
  nouveauMotDePasse: '/compte/nouveau-mot-de-passe',
  confirmer: '/compte/confirmer',
  autoriser: '/autoriser',
} as const;

/** Les ressources (`src/content/ressources/<slug>.md`) : une fiche pré-rendue par entrée. */
export const RESSOURCES = [
  'qu-est-ce-qu-obsidian',
  'qu-est-ce-qu-un-serveur-mcp',
  'sauvegarde-chiffree-secret-professionnel',
  'apportez-votre-ia',
  'accord-de-traitement-des-donnees',
  'qu-est-ce-que-la-licence-gplv3',
] as const;

export const PRERENDER_ROUTES: string[] = [
  ...Object.values(ROUTES),
  ...RESSOURCES.map((slug) => `${ROUTES.ressources}/${slug}`),
  '/404',
];
