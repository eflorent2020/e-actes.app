import { ChangeDetectionStrategy, Component } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import { EaDevicesPanel } from '../../../ui/devices-panel';

export const routeMeta: RouteMeta = {
  title: 'Appareils · Mon compte · alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Les applications de bureau reliées à votre compte alex-app.fr ; retirer un poste perdu ou volé.',
    },
  ],
};

/** Les apps de bureau reliées au compte (lien du courriel DEVICE_REVOKED, du plugin). */
@Component({
  selector: 'ea-compte-appareils',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaDevicesPanel],
  template: `<ea-devices-panel />`,
})
export default class AppareilsPage {}
