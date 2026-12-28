import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, Subject, finalize, share, tap } from 'rxjs';

import { OtpApi } from '../api/otp.api';
import type { OtpCodeRequest } from '../api/types';

/** Une demande de code en cours : ce qu'il faut confirmer. */
export interface StepUpPrompt {
  /** Résumé de l'action (« Nouveaux codes de secours »), ou générique. */
  action: string;
}

/**
 * La re-vérification avant une action sensible ⚿ (SPEC-00-socle.md §4.3, CONCEPTION-admin-otp.md §A2) : ouvre le
 * dialogue de code (ea-stepup-dialog, monté une fois dans App), envoie POST /auth/otp/step-up, puis laisse
 * l'intercepteur rejouer la requête. Une seule demande à la fois : les requêtes ⚿ concurrentes attendent la même.
 */
@Injectable({ providedIn: 'root' })
export class StepUp {
  private readonly otp = inject(OtpApi);

  /** La demande affichée, ou null. */
  readonly prompt = signal<StepUpPrompt | null>(null);
  /** Fin de validité de la dernière re-vérification (ISO), ou null. */
  readonly validUntil = signal<string | null>(null);
  readonly unlocked = computed(() => this.validUntil() !== null);

  private pending: Observable<void> | null = null;
  private answer: Subject<void> | null = null;

  /** Demande un code ; émet une fois vérifié, échoue si l'admin annule. Partagé entre requêtes concurrentes. */
  request(action = 'Action sensible'): Observable<void> {
    if (this.pending) return this.pending;
    const answer = new Subject<void>();
    this.answer = answer;
    this.prompt.set({ action });
    this.pending = answer.pipe(
      finalize(() => {
        this.pending = null;
        this.answer = null;
        this.prompt.set(null);
      }),
      share(),
    );
    return this.pending;
  }

  /** Le dialogue envoie le code ; succès → les requêtes en attente sont rejouées. */
  verify(code: OtpCodeRequest): Observable<{ validUntil: string }> {
    return this.otp.stepUp(code).pipe(
      tap((r) => {
        this.validUntil.set(r.validUntil);
        const answer = this.answer;
        answer?.next();
        answer?.complete();
      }),
    );
  }

  /** L'admin ferme le dialogue : les requêtes en attente échouent avec leur erreur d'origine. */
  cancel(): void {
    this.answer?.error(new Error('STEP_UP_CANCELLED'));
  }

  /** La validité est échue (bandeau) ou la session a changé. */
  expire(): void {
    this.validUntil.set(null);
  }
}
