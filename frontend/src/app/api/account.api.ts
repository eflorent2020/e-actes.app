import { Injectable, inject } from '@angular/core';
import type { Observable } from 'rxjs';

import { ApiClient } from './http';
import type { Account, BillingProfile, BillingRequest, Device, SiteSession } from './types';

/** The logged-in user's own account (tags Account, Password) and their desktop apps. */
@Injectable({ providedIn: 'root' })
export class AccountApi {
  private readonly api = inject(ApiClient);

  get(): Observable<Account> {
    return this.api.get<Account>('/account');
  }

  /** The whole profile; the answer is the normalised version (digits without separators). */
  saveBilling(body: BillingRequest): Observable<BillingProfile> {
    return this.api.put<BillingProfile>('/account/billing', body);
  }

  /** Revokes the other sessions and sends a notification email. 403 `WRONG_PASSWORD`. */
  changePassword(currentPassword: string, newPassword: string): Observable<void> {
    return this.api.put<void>('/account/password', { currentPassword, newPassword });
  }

  /** Nothing is deleted yet: an email with a confirmation link (1 h) is sent. 403 `WRONG_PASSWORD`. */
  requestDeletion(password: string): Observable<void> {
    return this.api.post<void>('/account/deletion', { password });
  }

  /** The emailed link: deletes the account for good (works without a session). 400 `INVALID_TOKEN`. */
  confirmDeletion(token: string): Observable<void> {
    return this.api.post<void>('/account/deletion/confirm', { token });
  }

  devices(): Observable<Device[]> {
    return this.api.get<Device[]>('/account/devices');
  }

  /** Immediate; `wipe` also asks the device to erase its vault if it comes back (best effort). */
  revokeDevice(id: string, wipe: boolean): Observable<void> {
    return this.api.delete<void>(`/account/devices/${encodeURIComponent(id)}`, { wipe });
  }

  /** Les sessions du site encore ouvertes (B8), la plus récemment utilisée d'abord. */
  sessions(): Observable<SiteSession[]> {
    return this.api.get<SiteSession[]>('/account/sessions');
  }

  /** Ferme une autre session (la courante se ferme par la déconnexion). */
  endSession(id: number): Observable<void> {
    return this.api.delete<void>(`/account/sessions/${id}`);
  }

  /** « Se déconnecter partout » : toutes les sessions sauf celle-ci. */
  endOtherSessions(): Observable<void> {
    return this.api.delete<void>('/account/sessions');
  }
}
