import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import { EaIcon } from './icon';

/**
 * Un secret affiché une seule fois (codes de secours, clé API — SPEC-00-socle.md §5, `ea-secret-once`) : copie
 * ou téléchargement **obligatoire** avant de pouvoir fermer, avertissement explicite. Le secret n'est jamais
 * journalisé ; le parent l'oublie à `done`.
 */
@Component({
  selector: 'ea-secret-once',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <div class="secret-once" role="region" [attr.aria-label]="title()">
      <p class="secret-once__warn">
        <ea-icon name="alert" [size]="16" />
        {{ warning() }}
      </p>
      <pre class="secret-once__value" tabindex="0">{{ text() }}</pre>
      <div class="secret-once__actions">
        <button type="button" class="btn btn--secondary btn--sm" (click)="copy()">
          <ea-icon name="copy" [size]="14" /> {{ copied() ? 'Copié' : 'Copier' }}
        </button>
        @if (extraCopy(); as extra) {
          <button type="button" class="btn btn--secondary btn--sm" (click)="copyExtra(extra.text)">
            <ea-icon name="copy" [size]="14" /> {{ extra.label }}
          </button>
        }
        @if (fileName(); as name) {
          <button type="button" class="btn btn--secondary btn--sm" (click)="download(name)">
            <ea-icon name="download" [size]="14" /> Télécharger
          </button>
        }
        @if (altSave(); as alt) {
          @if (!saved()) {
            <button type="button" class="btn btn--ghost btn--sm" (click)="saved.set(true)">
              {{ alt }}
            </button>
          }
        }
        <button
          type="button"
          class="btn btn--primary btn--sm"
          [disabled]="!saved()"
          (click)="done.emit()"
        >
          {{ doneLabel() }}
        </button>
      </div>
      <p class="field__hint" aria-live="polite">
        @if (saved()) {
          Conservé. Vous pouvez fermer : ce contenu ne sera plus jamais affiché.
        } @else {
          {{
            fileName() ? 'Copiez ou téléchargez avant de continuer.' : 'Copiez avant de continuer.'
          }}
        }
      </p>
    </div>
  `,
})
export class EaSecretOnce {
  readonly title = input.required<string>();
  /** Les lignes du secret (une clé, ou une liste de codes). */
  readonly lines = input.required<readonly string[]>();
  readonly warning = input(
    'Affiché une seule fois : notez-le maintenant, il ne pourra pas être relu.',
  );
  /** Le contenu du fichier à télécharger (par défaut : les lignes). */
  readonly fileText = input<string | null>(null);
  /** Nom du fichier proposé au téléchargement ; null : pas de téléchargement. */
  readonly fileName = input<string | null>(null);
  readonly doneLabel = input('J’ai conservé ces informations');
  /** Une seconde copie possible (ex. « Copier la configuration Copilot », clé comprise). */
  readonly extraCopy = input<{ label: string; text: string } | null>(null);
  /** Libellé d'une sortie sans copie (« Je l'ai notée autrement ») ; null : la copie est obligatoire. */
  readonly altSave = input<string | null>(null);
  readonly done = output<void>();

  protected readonly text = computed(() => this.lines().join('\n'));
  protected readonly copied = signal(false);
  protected readonly saved = signal(false);

  protected async copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.fileText() ?? this.text());
      this.copied.set(true);
      this.saved.set(true);
    } catch {
      /* presse-papiers refusé : le téléchargement reste possible */
    }
  }

  protected async copyExtra(text: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(text);
      this.copied.set(true);
      this.saved.set(true);
    } catch {
      /* presse-papiers refusé */
    }
  }

  protected download(name: string): void {
    const blob = new Blob([this.fileText() ?? this.text()], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = name;
    a.click();
    URL.revokeObjectURL(url);
    this.saved.set(true);
  }
}
