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
 *   /installation        Prérequis et installation
 *   /licence             Licence AGPLv3 du code source : texte intégral + LICENSE.md téléchargeable
 *   /mentions-legales /confidentialite
 *   /conditions-generales  Conditions générales d'utilisation et de vente (src/content/conditions-generales.md)
 *   /accessibilite       Déclaration d'accessibilité (legal design : l'essentiel, vérifié, limites, recours)
 *   /compte/connexion    Login (cookie de session, API same-origin /api)
 *   /compte              Mon compte, vue d'ensemble (gabarit pages/compte/(espace).page.ts : session requise)
 *   /compte/profil       Identité de facturation (raison sociale, adresse, SIREN, SIRET, TVA) ; ?retour=
 *   /compte/appareils    Apps de bureau reliées
 *   /compte/sauvegardes  Sauvegarde chiffrée
 *   /compte/securite     Mot de passe, demande de suppression du compte
 *   /compte/abonnement   Offre, essai — écran d'attente
 *   /compte/achats       Commandes ponctuelles, retour de paiement ?commande= — écran d'attente
 *   /compte/factures     Factures et avoirs — écran d'attente
 *   /compte/assistant-ia Assistant IA : consommation, crédits, clés — écran d'attente
 *   /compte/assistance   Assistance à distance : client RustDesk préréglé, demande de session
 *   /compte/supprimer?token=…   Le lien email de suppression du compte (POST au clic, sans session)
 *   /admin               Administration (gabarit pages/admin.page.ts : rôle ADMIN, second facteur) — cockpit
 *   /admin/securite      Second facteur de l'administrateur : inscription, codes de secours
 *   /admin/assistance    Demandes d'assistance à distance : se connecter (RustDesk), terminer
 *   /admin/composants    Banc d'essai des composants de données (données fictives, hors menu)
 *   /tarifs              Page de vente : offres et prix (indexée, dans le menu)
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
  installation: '/installation',
  licence: '/licence',
  mentionsLegales: '/mentions-legales',
  confidentialite: '/confidentialite',
  conditionsGenerales: '/conditions-generales',
  accessibilite: '/accessibilite',
  compte: '/compte',
  compteProfil: '/compte/profil',
  compteAppareils: '/compte/appareils',
  compteSauvegardes: '/compte/sauvegardes',
  compteSecurite: '/compte/securite',
  compteAbonnement: '/compte/abonnement',
  compteAchats: '/compte/achats',
  compteFactures: '/compte/factures',
  compteAssistantIa: '/compte/assistant-ia',
  compteAssistance: '/compte/assistance',
  supprimer: '/compte/supprimer',
  tarifs: '/tarifs',
  admin: '/admin',
  adminSecurite: '/admin/securite',
  adminAssistance: '/admin/assistance',
  adminComposants: '/admin/composants',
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
  'qu-est-ce-que-la-licence-agplv3',
  'facture-electronique-avocats',
  'quel-modele-d-ia-pour-un-avocat',
] as const;

/**
 * Les chemins que les emails du backend envoient (MailTemplates, CheckoutService…, relevés en phase 0 de
 * IMPLEMENTATION-socle.md) : chacun doit être pré-rendu (routes.spec.ts).
 */
export const EMAIL_LINK_PATHS = [
  '/compte',
  '/compte/abonnement',
  '/compte/sauvegardes',
  '/compte/appareils',
  '/compte/achats',
  '/compte/factures',
  '/compte/assistant-ia',
  '/compte/supprimer',
  '/compte/confirmer',
  '/compte/nouveau-mot-de-passe',
  '/compte/mot-de-passe-oublie',
  '/tarifs',
] as const;

export const PRERENDER_ROUTES: string[] = [
  ...Object.values(ROUTES),
  ...RESSOURCES.map((slug) => `${ROUTES.ressources}/${slug}`),
  '/404',
];
