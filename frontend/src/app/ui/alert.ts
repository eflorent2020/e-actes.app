import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { EaIcon } from './icon';

/** Bandeau de retour : erreur (role=alert), succès ou information (role=status). */
@Component({
  selector: 'ea-alert',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <div [class]="'alert alert--' + kind()" [attr.role]="kind() === 'error' ? 'alert' : 'status'">
      <ea-icon [name]="icon()" [size]="18" />
      <div class="alert__body"><ng-content /></div>
    </div>
  `,
})
export class EaAlert {
  readonly kind = input<'error' | 'ok' | 'info'>('info');
  protected readonly icon = computed(() =>
    this.kind() === 'error' ? 'alert' : this.kind() === 'ok' ? 'check' : 'info',
  );
}
