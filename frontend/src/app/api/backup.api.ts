import { Injectable, inject } from '@angular/core';
import type { Observable } from 'rxjs';

import type { AccountBackup } from '../auth/api';
import { ApiClient } from './http';

/** The encrypted backup as the account's owner sees it on the site (BACKUP-SPEC.md §7.6). */
@Injectable({ providedIn: 'root' })
export class BackupApi {
  private readonly api = inject(ApiClient);

  get(): Observable<AccountBackup> {
    return this.api.get<AccountBackup>('/account/backup');
  }

  /** Confirm or refuse a replacement or deletion asked from a device. */
  decideRequest(id: string, decision: 'confirm' | 'cancel'): Observable<void> {
    const path = decision === 'confirm' ? id : `${id}:cancel`;
    return this.api.post<void>(`/account/backup/confirmations/${encodeURIComponent(path)}`);
  }

  /** Quarantine: confirm the destruction, or ask for the state before (restored by the next device online). */
  decideQuarantine(n: number, decision: 'confirm' | 'restore'): Observable<void> {
    return this.api.post<void>(`/account/backup/quarantine/${n}:${decision}`);
  }
}
