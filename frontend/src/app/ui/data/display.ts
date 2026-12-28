import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

import { EaIcon } from '../icon';
import {
  type Tax,
  dateRelative,
  dateShort,
  dateTime,
  moneyCents,
  moneyMicros,
  signedPercent,
} from './format';
import { statusLook } from './status';

/** Un montant (SPEC-00-socle.md §5, `ea-money`) : centimes ou micro-euros, HT / TTC explicite. */
@Component({
  selector: 'ea-money',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span class="num">{{ text() }}</span>`,
})
export class EaMoney {
  readonly value = input.required<number>();
  readonly unit = input<'cents' | 'micros'>('cents');
  readonly tax = input<Tax>(null);
  /** Micro-euros au détail : 4 décimales. */
  readonly detail = input(false);
  protected readonly text = computed(() =>
    this.unit() === 'micros'
      ? moneyMicros(this.value(), this.detail(), this.tax())
      : moneyCents(this.value(), this.tax()),
  );
}

/** Une date : relative ou courte, la date exacte en info-bulle (`<time>`, lisible par les machines). */
@Component({
  selector: 'ea-date',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<time [attr.datetime]="value()" [title]="exact()">{{ text() }}</time>`,
})
export class EaDate {
  readonly value = input.required<string>();
  readonly mode = input<'relative' | 'short' | 'detail'>('relative');
  protected readonly exact = computed(() => dateTime(this.value()));
  protected readonly text = computed(() => {
    switch (this.mode()) {
      case 'short':
        return dateShort(this.value());
      case 'detail':
        return this.exact();
      default:
        return dateRelative(this.value());
    }
  });
}

/** Un statut (`ea-status-badge`) : libellé français, couleur **et** icône. */
@Component({
  selector: 'ea-status-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <span [class]="'badge badge--' + look().tone">
      <ea-icon [name]="look().icon" [size]="12" /> {{ look().label }}
    </span>
  `,
})
export class EaStatusBadge {
  readonly status = input.required<string>();
  protected readonly look = computed(() => statusLook(this.status()));
}

/**
 * Une tuile indicateur (`ea-stat`) : valeur (déjà formatée) en chiffres tabulaires, unité, variation signée et
 * colorée ; `goodWhenUp: false` pour un indicateur dont la hausse est mauvaise (coûts, erreurs). Contenu projeté :
 * une sparkline.
 */
@Component({
  selector: 'ea-stat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stat">
      <p class="stat__label">{{ label() }}</p>
      <p class="stat__value num">
        {{ value() }}
        @if (unit()) {
          <span class="stat__unit">{{ unit() }}</span>
        }
      </p>
      @if (delta() !== null) {
        <p [class]="'stat__delta stat__delta--' + tone()">
          {{ deltaText() }}
          @if (deltaLabel()) {
            <span class="stat__unit">{{ deltaLabel() }}</span>
          }
        </p>
      }
      <ng-content />
    </div>
  `,
})
export class EaStat {
  readonly label = input.required<string>();
  readonly value = input.required<string>();
  readonly unit = input('');
  /** Variation en pourcentage, ou null. */
  readonly delta = input<number | null>(null);
  readonly deltaLabel = input('');
  readonly goodWhenUp = input(true);
  protected readonly deltaText = computed(() => signedPercent(this.delta() ?? 0));
  protected readonly tone = computed(() => {
    const d = this.delta() ?? 0;
    if (d === 0) return 'flat';
    return d > 0 === this.goodWhenUp() ? 'good' : 'bad';
  });
}

/**
 * Une valeur à copier (`ea-copy-field` : URL de base, nom de modèle, clé masquée) : « Copié » annoncé aux
 * lecteurs d'écran ; `masked` affiche `•••` tant qu'on ne demande pas à voir. Jamais journalisée.
 */
@Component({
  selector: 'ea-copy-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <div class="copy-field">
      <span class="copy-field__label">{{ label() }}</span>
      <code class="copy-field__value">{{ shown() ? value() : '••••••••••••' }}</code>
      @if (masked()) {
        <button
          type="button"
          class="btn btn--ghost btn--sm"
          [attr.aria-pressed]="revealed()"
          (click)="revealed.set(!revealed())"
        >
          <ea-icon [name]="revealed() ? 'eye-off' : 'eye'" [size]="14" />
          {{ revealed() ? 'Masquer' : 'Afficher' }}
        </button>
      }
      <button type="button" class="btn btn--secondary btn--sm" (click)="copy()">
        <ea-icon [name]="copied() ? 'check' : 'copy'" [size]="14" /> Copier
      </button>
      <span class="visually-hidden" aria-live="polite">{{ copied() ? 'Copié' : '' }}</span>
    </div>
  `,
})
export class EaCopyField {
  readonly label = input.required<string>();
  readonly value = input.required<string>();
  readonly masked = input(false);
  protected readonly revealed = signal(false);
  protected readonly copied = signal(false);
  protected readonly shown = computed(() => !this.masked() || this.revealed());

  protected async copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.value());
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 2000);
    } catch {
      /* presse-papiers refusé : la valeur reste sélectionnable */
    }
  }
}

/** Un événement d'historique (commande, abonnement, grand livre). */
export interface TimelineEvent {
  at: string;
  title: string;
  actor?: string;
  detail?: string;
}

/** L'historique daté (`ea-timeline`), le plus récent en haut. */
@Component({
  selector: 'ea-timeline',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaDate],
  template: `
    <ol class="timeline">
      @for (e of events(); track $index) {
        <li class="timeline__item">
          <p class="timeline__title">{{ e.title }}</p>
          <p class="timeline__meta">
            <ea-date [value]="e.at" mode="detail" />
            @if (e.actor) {
              · {{ e.actor }}
            }
          </p>
          @if (e.detail) {
            <p class="timeline__detail">{{ e.detail }}</p>
          }
        </li>
      }
    </ol>
  `,
})
export class EaTimeline {
  readonly events = input.required<readonly TimelineEvent[]>();
}
