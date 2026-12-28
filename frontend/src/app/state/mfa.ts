import { Injectable, signal } from '@angular/core';

/**
 * L'état du second facteur de la session, partagé sans dépendance (l'intercepteur HTTP le lit et l'écrit sans
 * injecter AuthService, qui dépend lui-même du client HTTP).
 */
@Injectable({ providedIn: 'root' })
export class MfaState {
  /** La session attend le code de l'application (connexion d'un admin, ou vérification de plus de 12 h). */
  readonly pending = signal(false);
}
