import { FormGroup } from '@angular/forms';

import { TIMEOUT, toApiError } from '../api/api-error';
import type { FieldError, Problem } from './api';

/**
 * Les erreurs du backend sont des problem details RFC 9457 avec un `code` stable
 * (openapi.yaml, schema Problem). On les traduit en français, sans jamais révéler
 * si une adresse a un compte (le backend ne le révèle pas non plus). Table de SPEC-00-socle.md §3.4.
 */

/** Le problème d'une erreur d'appel (ApiError, ou HttpErrorResponse brute), ou null. */
export function problemOf(err: unknown): Problem | null {
  return toApiError(err).problem;
}

const GENERIC = 'Une erreur est survenue. Réessayez.';

const PROBLEM_MESSAGES: Record<string, string> = {
  // Compte et session
  INVALID_CREDENTIALS: 'Email ou mot de passe incorrect.',
  EMAIL_NOT_VERIFIED: 'Cette adresse n’est pas encore confirmée.',
  INVALID_TOKEN: 'Ce lien est invalide ou a expiré.',
  WRONG_PASSWORD: 'Le mot de passe est incorrect.',
  UNAUTHENTICATED: 'Votre session a expiré. Reconnectez-vous.',
  FORBIDDEN: 'Vous n’êtes pas autorisé à faire cela.',
  CSRF_FAILED: 'Votre session a expiré. Rechargez la page et réessayez.',
  RATE_LIMITED: 'Trop de tentatives. Patientez un moment avant de réessayer.',
  VALIDATION_FAILED: 'Certains champs ne sont pas valides.',
  NOT_FOUND: 'Cet élément n’existe pas ou plus.',
  INTERNAL_ERROR: 'Le service rencontre un problème. Réessayez dans un instant.',
  INVALID_AUTHORIZATION_REQUEST:
    'Ce lien d’autorisation n’est pas valide ou a expiré. Relancez la connexion depuis l’application.',
  RESOURCE_NOT_ALLOWED: 'Votre compte n’a pas accès à ces services : un abonnement est nécessaire.',
  SELF_REVOKE: 'Vous ne pouvez pas retirer l’appareil depuis lequel vous agissez.',
  // Second facteur des administrateurs (CONCEPTION-admin-otp.md)
  MFA_REQUIRED: 'Confirmez votre identité avec le code de votre application.',
  MFA_ENROLLMENT_REQUIRED: 'Activez d’abord la double authentification de votre compte.',
  STEP_UP_REQUIRED: 'Cette action demande un code de votre application.',
  INVALID_OTP: 'Code incorrect, expiré ou déjà utilisé. Saisissez le code affiché maintenant.',
  ENROLLMENT_EXPIRED: 'L’activation a expiré (10 minutes). Recommencez.',
  OTP_LOCKED:
    'Trop de codes erronés : la saisie est bloquée 15 minutes. Un autre administrateur peut vous débloquer.',
  OTP_ALREADY_ENROLLED:
    'La double authentification est déjà active : confirmez d’abord avec un code pour la remplacer.',
  OTP_NOT_ENROLLED: 'La double authentification n’est pas encore activée.',
  OTP_NOT_CONFIGURED: 'La double authentification n’est pas disponible sur ce serveur.',
  CANNOT_RESET_SELF: 'Un autre administrateur doit réinitialiser votre second facteur.',
  CANNOT_DEMOTE_SELF: 'Vous ne pouvez pas retirer votre propre rôle d’administrateur.',
  // Facturation et assistant IA
  BILLING_PROFILE_REQUIRED:
    'Renseignez d’abord l’identité de facturation (raison sociale, adresse, SIREN).',
  BILLING_NOT_CONFIGURED: 'Les souscriptions ouvrent bientôt.',
  BILLING_DISABLED: 'Les souscriptions ouvrent bientôt.',
  ALREADY_SUBSCRIBED: 'Vous avez déjà une offre : changez de niveau depuis votre abonnement.',
  TRIAL_ALREADY_USED:
    'Votre cabinet a déjà bénéficié de l’essai ; vous pouvez souscrire directement.',
  NOT_ELIGIBLE: 'Cette recharge demande l’offre avec IA.',
  AI_PLAN_REQUIRED: 'Cette recharge demande l’offre avec IA.',
  TOP_UP_NOT_ALLOWED: 'Cette recharge demande l’offre avec IA.',
  TOO_MANY_PENDING: 'Plusieurs paiements sont déjà en attente : terminez-les ou patientez 24 h.',
  LLM_ACCESS_REQUIRED: 'L’assistant IA n’est pas inclus dans votre offre.',
  LLM_NOT_CONFIGURED: 'L’assistant IA n’est pas encore disponible.',
  TOO_MANY_KEYS: 'Vous avez atteint le nombre maximal de clés : révoquez-en une d’abord.',
  // Administration
  MANAGED_ROLE: 'Ce rôle dépend d’un produit : accordez le produit (onglet Droits).',
  IN_USE: 'Utilisé : désactivez-le plutôt que de le supprimer.',
};

/** « 45 s », « 2 min » : le délai d'un Retry-After, en secondes sous la minute. */
export function waitText(seconds: number): string {
  return seconds < 60 ? `${Math.ceil(seconds)} s` : `${Math.ceil(seconds / 60)} min`;
}

/** Le message à montrer en bandeau pour n'importe quelle erreur d'appel à l'API. */
export function authErrorMessage(err: unknown): string {
  const error = toApiError(err);
  if (error.code === TIMEOUT) return 'Le serveur met trop de temps à répondre. Réessayez.';
  if (error.unreachable) return 'Impossible de joindre le serveur. Vérifiez votre connexion.';
  if (!error.problem) return error.serverFault ? PROBLEM_MESSAGES['INTERNAL_ERROR'] : GENERIC;
  if (error.code === 'RATE_LIMITED' && error.retryAfter) {
    return `Trop de tentatives. Réessayez dans ${waitText(error.retryAfter)}.`;
  }
  return PROBLEM_MESSAGES[error.code] ?? GENERIC;
}

/** true si l'erreur est un ApiError (ou une réponse HTTP) portant ce code. */
export function hasCode(err: unknown, code: string): boolean {
  return toApiError(err).code === code;
}

const FIELD_CODE_MESSAGES: Record<string, string> = {
  TOO_SHORT: 'Au moins 12 caractères.',
  TOO_LONG: 'Au plus 128 caractères.',
  SAME_AS_EMAIL: 'Le mot de passe ne peut pas être votre adresse email.',
  INVALID: 'Cette valeur n’est pas valide.',
  INVALID_SIREN: 'Un SIREN comporte 9 chiffres, et sa clé de contrôle doit être juste.',
  INVALID_POSTAL_CODE: 'Un code postal français comporte 5 chiffres.',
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
