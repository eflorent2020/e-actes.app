import { Injectable, inject } from '@angular/core';
import type { Observable } from 'rxjs';

import { ApiClient } from './http';
import type { OtpCodeRequest, OtpRecoveryCodes, OtpStatus } from './types';

/** What `POST /auth/otp/enroll` returns once: the secret, to draw as a QR code. */
export interface OtpEnrollment {
  otpauthUri: string;
  secretBase32: string;
  expiresAt: string;
}

/** The administrators' second factor (tag Admin security, CONCEPTION-admin-otp.md). */
@Injectable({ providedIn: 'root' })
export class OtpApi {
  private readonly api = inject(ApiClient);

  /** Also answered to a pending session. */
  status(): Observable<OtpStatus> {
    return this.api.get<OtpStatus>('/auth/otp/status');
  }

  /** Login, or again after 12 h. 400 `INVALID_OTP`, 429 `OTP_LOCKED`. Renews the session cookie. */
  verify(code: OtpCodeRequest): Observable<void> {
    return this.api.post<void>('/auth/otp/verify', code);
  }

  /** A fresh code before a sensitive action: valid 5 minutes for the session. */
  stepUp(code: OtpCodeRequest): Observable<{ validUntil: string }> {
    return this.api.post<{ validUntil: string }>('/auth/otp/step-up', code);
  }

  /** Start (or replace) the setup; expires after 10 minutes. 409 `OTP_ALREADY_ENROLLED` without a step-up. */
  enroll(password: string): Observable<OtpEnrollment> {
    return this.api.post<OtpEnrollment>('/auth/otp/enroll', { password });
  }

  cancelEnrollment(): Observable<void> {
    return this.api.delete<void>('/auth/otp/enroll');
  }

  /** The factor becomes active, the session verified; the 10 recovery codes, shown this once. */
  confirmEnrollment(code: string): Observable<OtpRecoveryCodes> {
    return this.api.post<OtpRecoveryCodes>('/auth/otp/enroll/confirm', { code });
  }

  /** New recovery codes; the old ones stop working. */
  regenerateRecoveryCodes(): Observable<OtpRecoveryCodes> {
    return this.api.post<OtpRecoveryCodes>('/auth/otp/recovery-codes', {}, undefined, {
      stepUpLabel: 'Générer de nouveaux codes de secours (les anciens cesseront de fonctionner)',
    });
  }
}
