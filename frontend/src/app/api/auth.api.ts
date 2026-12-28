import { Injectable, inject } from '@angular/core';
import type { Observable } from 'rxjs';

import type {
  AuthorizationPreview,
  AuthorizationRequest,
  AuthorizeBody,
  LoginRequest,
  RegisterRequest,
  ResetPasswordRequest,
} from '../auth/api';
import { ApiClient } from './http';
import type { Account } from './types';

/** Registration, session, lost password, and the desktop app's consent (tags Registration, Session, Password). */
@Injectable({ providedIn: 'root' })
export class AuthApi {
  private readonly api = inject(ApiClient);

  /** 200 + Account; for an administrator with a second factor `mfaRequired: true` (session pending). */
  login(body: LoginRequest): Observable<Account> {
    return this.api.post<Account>('/auth/login', body);
  }

  logout(): Observable<void> {
    return this.api.post<void>('/auth/logout');
  }

  register(body: RegisterRequest): Observable<unknown> {
    return this.api.post('/auth/register', body);
  }

  /** 202 whatever the address (no account enumeration). */
  forgotPassword(email: string): Observable<unknown> {
    return this.api.post('/auth/password/forgot', { email });
  }

  resetPassword(body: ResetPasswordRequest): Observable<void> {
    return this.api.post<void>('/auth/password/reset', body);
  }

  /** Consumes the emailed link and opens the session. */
  verifyEmail(token: string): Observable<Account> {
    return this.api.post<Account>('/auth/verify-email', { token });
  }

  resendVerification(email: string): Observable<unknown> {
    return this.api.post('/auth/verify-email/resend', { email });
  }

  checkAuthorization(request: AuthorizationRequest): Observable<AuthorizationPreview> {
    return this.api.post<AuthorizationPreview>('/oauth/authorize/check', request);
  }

  authorize(body: AuthorizeBody): Observable<{ redirectTo: string }> {
    return this.api.post<{ redirectTo: string }>('/oauth/authorize', body);
  }
}
