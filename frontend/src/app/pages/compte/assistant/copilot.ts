import { ChangeDetectionStrategy, Component, input, signal } from '@angular/core';

import { type KeyCheck, checkKey } from '../../../api/llm-key.api';
import type { LlmClientConfig } from '../../../api/types';
import { EaAlert } from '../../../ui/alert';
import { EaCopyField } from '../../../ui/data/display';
import { moneyMicros } from '../../../ui/data/format';
import { EaIcon } from '../../../ui/icon';
import { copilotConfigText } from './keys.logic';

/**
 * Configurer Copilot (SPEC-10-espace-client.md §4.5) : le plugin ne peut pas écrire la clé dans Copilot, l'avocat la
 * colle une fois. URL de base et modèle à copier (B9), modèles disponibles avec leur zone et leur prix, test d'une
 * clé collée (jamais stockée, oubliée aussitôt).
 */
@Component({
  selector: 'ea-ai-copilot',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert, EaCopyField, EaIcon],
  template: `
    <ol class="steps-list">
      <li>Obsidian → Réglages → Copilot → <strong>Model</strong> → « Add Custom Model ».</li>
      <li><strong>Provider</strong> : « OpenAI Format » (3rd party).</li>
      <li>
        <ea-copy-field
          label="Base URL"
          [value]="config()?.baseUrl ?? 'https://api.alex-app.fr/llm/v1'"
        />
      </li>
      <li>
        <ea-copy-field label="Model name" [value]="config()?.defaultModel ?? 'auto'" />
        <p class="field__hint">
          « auto » laisse alex-app.fr choisir le modèle conseillé
          @if (config()?.recommendedModel; as m) {
            (aujourd’hui : {{ m }})
          }
          ; vous pouvez aussi nommer un modèle de la liste ci-dessous.
        </p>
      </li>
      <li>
        <strong>API key</strong> : votre clé <code>alx_…</code> —
        <a href="#cles">créez-en une</a> si vous n’en avez pas, ou régénérez-la si vous l’avez
        perdue.
      </li>
      <li>« Verify », puis choisissez ce modèle comme modèle par défaut.</li>
    </ol>
    <p class="field__hint">
      <ea-icon name="info" [size]="14" /> Activez le streaming : les modèles de raisonnement peuvent
      réfléchir plusieurs minutes avant de répondre.
    </p>
    <p class="secret-once__actions">
      <button type="button" class="btn btn--secondary btn--sm" (click)="copyConfig()">
        <ea-icon name="copy" [size]="14" />
        {{ copied() ? 'Configuration copiée' : 'Copier la configuration' }}
      </button>
    </p>

    @if (config()?.models?.length) {
      <table class="models">
        <caption class="visually-hidden">
          Modèles disponibles
        </caption>
        <thead>
          <tr>
            <th scope="col">Modèle</th>
            <th scope="col">Prestataire</th>
            <th scope="col">Zone</th>
            <th scope="col" class="end">€ HT / million de tokens (entrée · sortie)</th>
          </tr>
        </thead>
        <tbody>
          @for (m of config()!.models; track m.id) {
            <tr>
              <td>
                <code>{{ m.id }}</code>
                @if (m.isDefault) {
                  <span class="badge badge--info">conseillé</span>
                }
              </td>
              <td>{{ m.provider }}</td>
              <td>{{ m.regionLabel }}</td>
              <td class="end num">
                @if (m.priceEurPerMtok; as p) {
                  {{ price(p.input) }} · {{ price(p.output) }}
                } @else {
                  —
                }
              </td>
            </tr>
          }
        </tbody>
      </table>
    }

    <h3 class="section-title">Tester ma configuration</h3>
    <form class="form key-form" (submit)="test($event)" novalidate>
      <label class="field">
        <span class="field__label">Collez votre clé</span>
        <input
          class="input"
          type="password"
          autocomplete="off"
          spellcheck="false"
          placeholder="alx_…"
          [value]="key()"
          (input)="key.set($any($event.target).value)"
        />
        <span class="field__hint"
          >La clé n’est ni enregistrée ni envoyée ailleurs qu’au service de l’assistant.</span
        >
      </label>
      <div>
        <button
          class="btn btn--secondary btn--sm"
          type="submit"
          [disabled]="testing() || !key().trim()"
        >
          {{ testing() ? 'Test…' : 'Tester' }}
        </button>
      </div>
      @if (result(); as r) {
        @if (r.ok) {
          <ea-alert kind="ok">
            Clé valide · {{ r.models }} modèle{{ r.models > 1 ? 's' : '' }} disponible{{
              r.models > 1 ? 's' : ''
            }}
            @if (r.remainingMicroEur !== null) {
              · {{ money(r.remainingMicroEur) }} restants
            }
          </ea-alert>
        } @else {
          <ea-alert kind="error">{{ r.message }}</ea-alert>
        }
      }
    </form>
  `,
})
export class EaAiCopilot {
  readonly config = input<LlmClientConfig | null>(null);
  protected readonly key = signal('');
  protected readonly testing = signal(false);
  protected readonly result = signal<KeyCheck | null>(null);
  protected readonly copied = signal(false);
  protected readonly money = (m: number) => moneyMicros(m);
  protected readonly price = (v: number | undefined) =>
    v == null ? '—' : new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 2 }).format(v);

  protected async copyConfig(): Promise<void> {
    try {
      await navigator.clipboard.writeText(copilotConfigText(this.config(), null));
      this.copied.set(true);
    } catch {
      /* presse-papiers refusé */
    }
  }

  /** Essaie la clé, puis l'oublie (le champ est vidé quel que soit le résultat). */
  protected async test(event: Event): Promise<void> {
    event.preventDefault();
    const key = this.key().trim();
    if (!key) return;
    this.testing.set(true);
    this.result.set(await checkKey(key));
    this.key.set('');
    this.testing.set(false);
  }
}
