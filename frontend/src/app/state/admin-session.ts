import { Injectable, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';

import { OtpApi } from '../api/otp.api';
import type { OtpStatus } from '../api/types';
import { StepUp } from './step-up';

/** L'état du second facteur de l'admin connecté, partagé par le gabarit /admin et ses écrans. */
@Injectable({ providedIn: 'root' })
export class AdminSession {
  private readonly otp = inject(OtpApi);
  private readonly stepUp = inject(StepUp);

  /** null tant que GET /auth/otp/status n'a pas répondu. */
  readonly status = signal<OtpStatus | null>(null);

  load(): Observable<OtpStatus> {
    return this.otp.status().pipe(
      tap((s) => {
        this.status.set(s);
        // La vérification de la connexion vaut aussi re-vérification ⚿ pendant 5 minutes (côté serveur).
        if (s.stepUpValidUntil) this.stepUp.validUntil.set(s.stepUpValidUntil);
      }),
    );
  }
}
