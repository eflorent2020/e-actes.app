import { HttpErrorResponse } from '@angular/common/http';
import { FormGroup } from '@angular/forms';

import type { FieldError, Problem } from './api';

/**
 * Les erreurs du backend sont des problem details RFC 9457 avec un `code` stable
 * (openapi.yaml, schema Problem). On les traduit en français, sans jamais révéler
 * si une adresse a un compte (le backend ne le révèle pas non plus).
 */

export function problemOf(err: unknown): Problem | null {
  if (err instanceof HttpErrorResponse && err.error && typeof err.error === 'object') {
    const body = err.error as Record<string, unknown>;
    if (typeof body['code'] === 'string') return body as unknown as Problem;
  }
  return null;
}

const PROBLEM_MESSAGES: Record<string, string> = {
  INVALID_CREDENTIALS: 'Email ou mot de passe incorrect.',
  EMAIL_NOT_VERIFIED: 'Cette adresse n’est pas encore confirmée.',
  INVALID_TOKEN: 'Ce lien est invalide ou a expiré.',
  WRONG_PASSWORD: 'Le mot de passe est incorrect.',
  UNAUTHENTICATED: 'Votre session a expiré. Reconnectez-vous.',
  FORBIDDEN: 'Vous n’êtes pas autorisé à faire cela.',
  CSRF_FAILED: 'Votre session a expiré. Rechargez la page et réessayez.',
  RATE_LIMITED: 'Trop de tentatives. Patientez un moment avant de réessayer.',
  VALIDATION_FAILED: 'Certains champs ne sont pas valides.',
  INTERNAL_ERROR: 'Le service rencontre un problème. Réessayez dans un instant.',
  INVALID_AUTHORIZATION_REQUEST:
    'Ce lien d’autorisation n’est pas valide ou a expiré. Relancez la connexion depuis l’application.',
  RESOURCE_NOT_ALLOWED: 'Votre compte n’a pas accès à ces services : un abonnement est nécessaire.',
};

function retryAfterSeconds(err: unknown): number | null {
  if (!(err instanceof HttpErrorResponse)) return null;
  const value = Number(err.headers.get('Retry-After'));
  return Number.isFinite(value) && value > 0 ? value : null;
}

/** Le message à montrer en bandeau pour n'importe quelle erreur d'un appel d'authentification. */
export function authErrorMessage(err: unknown): string {
  if (err instanceof HttpErrorResponse && err.status === 0) {
    return 'Impossible de joindre le serveur. Vérifiez votre connexion.';
  }
  const problem = problemOf(err);
  if (!problem) return 'Une erreur est survenue. Réessayez.';
  if (problem.code === 'RATE_LIMITED') {
    const seconds = retryAfterSeconds(err);
    if (seconds) return `Trop de tentatives. Réessayez dans ${Math.ceil(seconds / 60)} min.`;
  }
  return PROBLEM_MESSAGES[problem.code] ?? 'Une erreur est survenue. Réessayez.';
}

const FIELD_CODE_MESSAGES: Record<string, string> = {
  TOO_SHORT: 'Au moins 12 caractères.',
  TOO_LONG: 'Au plus 128 caractères.',
  SAME_AS_EMAIL: 'Le mot de passe ne peut pas être votre adresse email.',
  INVALID: 'Cette valeur n’est pas valide.',
  INVALID_SIREN: 'Un SIREN comporte 9 chiffres, et sa clé de contrôle doit être juste.',
  INVALID_SIRET: 'Un SIRET comporte 14 chiffres, et sa clé de contrôle doit être juste.',
  SIRET_MISMATCH: 'Ce SIRET ne commence pas par le SIREN saisi.',
  INVALID_VAT: 'Un numéro de TVA français est FR, 2 chiffres, puis les 9 chiffres du SIREN.',
};

function serverFieldText(error: FieldError): string {
  return FIELD_CODE_MESSAGES[error.code] ?? 'Cette valeur n’est pas valide.';
}

/**
 * Pose les erreurs de champ du backend (VALIDATION_FAILED, `errors[]`) sur les contrôles du
 * formulaire. Renvoie true si au moins une erreur a été posée ; false → bandeau générique.
 */
export function applyServerErrors(form: FormGroup, err: unknown): boolean {
  const problem = problemOf(err);
  if (problem?.code !== 'VALIDATION_FAILED' || !problem.errors?.length) return false;
  for (const error of problem.errors) {
    const control = form.get(error.field);
    if (!control) continue;
    control.setErrors({ server: serverFieldText(error) });
    control.markAsTouched();
  }
  return true;
}
