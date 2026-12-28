import { HttpContextToken, HttpErrorResponse, type HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, switchMap, throwError } from 'rxjs';

import { StepUp } from '../state/step-up';

/** Le résumé de l'action, montré dans le dialogue de code (`ApiClient` le pose via `stepUpLabel`). */
export const STEP_UP_LABEL = new HttpContextToken<string>(() => 'Action sensible');

/** Les appels du second facteur lui-même ne déclenchent jamais de re-vérification. */
const OTP_SELF = /\/api\/auth\/otp\/(verify|step-up|status)$/;

/** Fonction pure, testée : faut-il demander un code puis rejouer cette requête ? */
export function needsStepUp(url: string, status: number, body: unknown): boolean {
  if (status !== 403 || OTP_SELF.test(url.split('?')[0])) return false;
  const code = body && typeof body === 'object' ? (body as Record<string, unknown>)['code'] : null;
  return code === 'STEP_UP_REQUIRED';
}

/**
 * `403 STEP_UP_REQUIRED` (SPEC-00-socle.md §4.3) : dialogue « Confirmez avec votre application », puis la requête
 * est **rejouée une seule fois** ; annulée → l'erreur d'origine remonte à l'écran. Seule exception à la règle
 * « une écriture n'est jamais rejouée » : le serveur l'a refusée sans l'exécuter.
 */
export const stepUpInterceptor: HttpInterceptorFn = (req, next) => {
  const stepUp = inject(StepUp);
  return next(req).pipe(
    catchError((err: unknown) => {
      if (!(err instanceof HttpErrorResponse) || !needsStepUp(req.url, err.status, err.error)) {
        return throwError(() => err);
      }
      return stepUp.request(req.context.get(STEP_UP_LABEL)).pipe(
        catchError(() => throwError(() => err)),
        switchMap(() => next(req)),
      );
    }),
  );
};
