import { ChangeDetectionStrategy, Component } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import { EaBackupPanel } from '../../../ui/backup-panel';

export const routeMeta: RouteMeta = {
  title: 'Sauvegardes · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content: 'La sauvegarde chiffrée de votre coffre : état, postes, demandes à confirmer.',
    },
  ],
};

/** La sauvegarde chiffrée (liens des courriels BACKUP_*). */
@Component({
  selector: 'ea-compte-sauvegardes',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaBackupPanel],
  template: `<ea-backup-panel />`,
})
export default class SauvegardesPage {}
