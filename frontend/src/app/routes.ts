/**
 * Site routes, in a module without Angular: vite.config.ts imports it for the pre-render list and the
 * sitemap, pages import it for navigation. Add every new page here, otherwise it is not pre-rendered
 * (the static server answers 404).
 *
 *   /                    Accueil : la promesse, le workflow, les preuves
 *   /securite            Sécurité et secret professionnel : ce qui sort du poste, ce qui n'en sort jamais
 *   /assistant-ia        Le workflow assistant IA : ingénierie de contexte, anonymisation, garde-fous
 *   /fonctionnalites     La gestion du cabinet : dossiers, pièces, délais, audiences, courrier
 *   /facturation         Temps passé, facturation électronique, règlements
 *   /demarrer            Prérequis et installation
 *   /mentions-legales /confidentialite
 */

export const SITE_URL = 'https://www.e-actes.app';

export const ROUTES = {
  accueil: '/',
  securite: '/securite',
  assistant: '/assistant-ia',
  fonctionnalites: '/fonctionnalites',
  facturation: '/facturation',
  demarrer: '/demarrer',
  mentionsLegales: '/mentions-legales',
  confidentialite: '/confidentialite',
} as const;

export const PRERENDER_ROUTES: string[] = [...Object.values(ROUTES), '/404'];
