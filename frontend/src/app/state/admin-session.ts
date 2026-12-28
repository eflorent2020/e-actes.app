import { Injectable, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';

import { OtpApi } from '../api/otp.api';
import type { OtpStatus } from '../api/types';

/** L'état du second facteur de l'admin connecté, partagé par le gabarit /admin et ses écrans. */
@Injectable({ providedIn: 'root' })
export class AdminSession {
  private readonly otp = inject(OtpApi);

  /** null tant que GET /auth/otp/status n'a pas répondu. */
  readonly status = signal<OtpStatus | null>(null);

  load(): Observable<OtpStatus> {
    return this.otp.status().pipe(tap((s) => this.status.set(s)));
  }
}
