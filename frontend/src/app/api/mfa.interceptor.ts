import { HttpErrorResponse, type HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';

import { ROUTES } from '../routes';
import { MfaState } from '../state/mfa';

/** Ce que l'intercepteur fait d'une erreur : rien, retour à l'étape « code », ou inscription du facteur. */
export type MfaReaction = 'none' | 'verify' | 'enroll';

/** Fonction pure, testée : la réaction à une réponse en erreur d'une requête `url`. */
export function mfaReaction(url: string, status: number, body: unknown): MfaReaction {
  // Les appels du second facteur gèrent eux-mêmes leurs erreurs (code faux, verrouillage…).
  if (url.includes('/api/auth/otp/')) return 'none';
  const code = body && typeof body === 'object' ? (body as Record<string, unknown>)['code'] : null;
  if (status === 401 && code === 'MFA_REQUIRED') return 'verify';
  if (status === 403 && code === 'MFA_ENROLLMENT_REQUIRED') return 'enroll';
  return 'none';
}

/**
 * Second facteur expiré ou absent en cours de navigation (SPEC-00-socle.md §4.2) : `401 MFA_REQUIRED` (vérifiée
 * il y a plus de 12 h) → étape « code » de la connexion, qui ramène à la page courante ; `403
 * MFA_ENROLLMENT_REQUIRED` → /admin/securite. L'erreur continue jusqu'à l'écran (il affiche son état d'erreur).
 */
export const mfaInterceptor: HttpInterceptorFn = (req, next) => {
  const mfa = inject(MfaState);
  const router = inject(Router);
  return next(req).pipe(
    catchError((err: unknown) => {
      if (err instanceof HttpErrorResponse) {
        const reaction = mfaReaction(req.url, err.status, err.error);
        if (reaction === 'verify') {
          mfa.pending.set(true);
          void router.navigate([ROUTES.connexion], { queryParams: { retour: router.url } });
        } else if (reaction === 'enroll' && !router.url.startsWith(ROUTES.adminSecurite)) {
          void router.navigateByUrl(ROUTES.adminSecurite);
        }
      }
      return throwError(() => err);
    }),
  );
};
