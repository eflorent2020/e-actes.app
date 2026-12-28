import { PLATFORM_ID, inject } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { type CanActivateFn, Router, type UrlTree } from '@angular/router';

import { ROUTES } from '../routes';
import { AuthService } from './auth.service';

/** L'adresse de connexion qui ramènera à `url` une fois connecté. */
export function loginUrlTree(router: Router, url: string): UrlTree {
  return router.createUrlTree([ROUTES.connexion], { queryParams: { retour: url } });
}

/**
 * Session requise (SPEC-00-socle.md §4.1). Ce n'est pas une sécurité — le serveur décide de tout — mais cela
 * évite un écran vide. Au pré-rendu et tant que la sonde de session n'a pas répondu, la page s'affiche (état
 * « vérification ») : c'est le gabarit qui redirige quand la sonde conclut à l'absence de session.
 */
export const authGuard: CanActivateFn = (_route, state) => {
  if (!isPlatformBrowser(inject(PLATFORM_ID))) return true;
  const auth = inject(AuthService);
  if (!auth.checked() || auth.account()) return true;
  return loginUrlTree(inject(Router), state.url);
};
