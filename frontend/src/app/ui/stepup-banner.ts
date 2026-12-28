import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';

import { StepUp } from '../state/step-up';
import { EaIcon } from './icon';

/**
 * Minutes restantes avant `until` (au plus proche, au moins 1 tant que c'est valide : « 6 min » pour une validité de
 * 5 minutes à cause d'un écart d'horloge serait faux), ou 0 si échu. Fonction pure, testée.
 */
export function minutesLeft(until: string | null, now: number): number {
  if (!until) return 0;
  const ms = Date.parse(until) - now;
  return ms > 0 ? Math.max(1, Math.round(ms / 60_000)) : 0;
}

/**
 * « Actions sensibles déverrouillées · 4 min » (SPEC-00-socle.md §4.3) : évite de redemander un code pour une
 * série d'actions ⚿, et rappelle que la fenêtre est ouverte. Disparaît à l'échéance.
 */
@Component({
  selector: 'ea-stepup-banner',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    @if (left() > 0) {
      <p class="stepup-banner" role="status">
        <ea-icon name="lock" [size]="14" /> Actions sensibles déverrouillées · {{ left() }} min
      </p>
    }
  `,
})
export class EaStepUpBanner {
  private readonly stepUp = inject(StepUp);
  private readonly now = signal(Date.now());
  protected readonly left = computed(() => minutesLeft(this.stepUp.validUntil(), this.now()));

  constructor() {
    const timer = setInterval(() => {
      this.now.set(Date.now());
      if (this.stepUp.validUntil() && this.left() === 0) this.stepUp.expire();
    }, 15_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }
}
