import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';

import { LlmApi } from '../../../api/llm.api';
import { authErrorMessage } from '../../../auth/auth-errors';
import { AccountSummary } from '../../../state/account-summary';
import { EaAlert } from '../../../ui/alert';

/** Alertes de consommation (SPEC-10-espace-client.md §4.6) : « ne pas m'alerter avant 100 % ». */
@Component({
  selector: 'ea-ai-alerts',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert],
  template: `
    <p class="field__hint">
      Seuils de votre offre :
      {{ thresholds().length ? thresholds().join(' %, ') + ' %' : '—' }} de l’inclus du mois.
    </p>
    @if (error(); as message) {
      <ea-alert kind="error">{{ message }}</ea-alert>
    }
    <label class="check">
      <input type="checkbox" [checked]="optOut()" [disabled]="busy()" (change)="toggle()" />
      <span>Ne pas m’alerter avant 100 %</span>
    </label>
    <p class="field__hint">L’alerte à 100 % et les emails de sécurité sont toujours envoyés.</p>
  `,
})
export class EaAiAlerts {
  private readonly summary = inject(AccountSummary);
  private readonly llm = inject(LlmApi);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly optOut = computed(() => this.summary.usage().value?.alerts_opt_out ?? false);
  protected readonly thresholds = computed(
    () => this.summary.usage().value?.alert_thresholds ?? [],
  );

  protected toggle(): void {
    this.busy.set(true);
    this.error.set(null);
    this.llm.setAlertsOptOut(!this.optOut()).subscribe({
      next: () => {
        this.busy.set(false);
        this.summary.reload();
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(authErrorMessage(err));
      },
    });
  }
}
