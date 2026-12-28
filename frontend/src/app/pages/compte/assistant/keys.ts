import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { LlmApi } from '../../../api/llm.api';
import type { LlmApiKey, LlmClientConfig, LlmKeyCreated, LlmKeyRequest } from '../../../api/types';
import { authErrorMessage } from '../../../auth/auth-errors';
import { EaAlert } from '../../../ui/alert';
import { EaConfirmDialog } from '../../../ui/confirm-dialog';
import { EaDate } from '../../../ui/data/display';
import { moneyMicros } from '../../../ui/data/format';
import { EaIcon } from '../../../ui/icon';
import { EaSecretOnce } from '../../../ui/secret-once';
import { EaError, EaSkeleton } from '../../../ui/states';
import {
  MAX_ACTIVE_KEYS,
  activeKeys,
  copilotConfigText,
  eurosToMicros,
  regenerateRequest,
} from './keys.logic';

/** Ce que l'écran affiche une seule fois : la clé créée et, après une régénération, l'ancienne à révoquer. */
interface Shown {
  created: LlmKeyCreated;
  replaces: LlmApiKey | null;
}

/**
 * Clés API (SPEC-10-espace-client.md §4.4) : la clé n'est stockée que sous forme d'empreinte, elle est **affichée
 * une seule fois** à sa création ; « Je ne retrouve plus ma clé » en crée une nouvelle aux mêmes réglages et
 * propose de révoquer l'ancienne. La clé en clair quitte la mémoire du composant à la fermeture.
 */
@Component({
  selector: 'ea-ai-keys',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaAlert, EaConfirmDialog, EaDate, EaIcon, EaSecretOnce, EaError, EaSkeleton],
  template: `
    @if (shown(); as s) {
      <ea-secret-once
        title="Votre nouvelle clé API"
        warning="Cette clé ne sera plus jamais affichée. Copiez-la maintenant dans Copilot ou votre gestionnaire de mots de passe."
        [lines]="[s.created.key ?? '']"
        [extraCopy]="{
          label: 'Copier la configuration Copilot',
          text: configText(s.created.key ?? ''),
        }"
        altSave="Je l’ai notée autrement"
        doneLabel="J’ai copié la clé"
        (done)="closeShown()"
      />
      @if (s.replaces; as old) {
        <label class="check">
          <input type="checkbox" [checked]="revokeOld()" (change)="revokeOld.set(!revokeOld())" />
          <span>
            Révoquer l’ancienne clé « {{ old.name }} » ({{ old.prefix }}…) en fermant — décochez
            pour la garder le temps de mettre à jour un autre poste.
          </span>
        </label>
      }
      <p class="field__hint">Un email vous confirme la création de chaque clé.</p>
    } @else {
      @if (error(); as message) {
        <ea-alert kind="error">{{ message }}</ea-alert>
      }
      @if (done(); as message) {
        <ea-alert kind="ok">{{ message }}</ea-alert>
      }

      @if (keys() === null) {
        <ea-skeleton [lines]="3" label="Chargement des clés…" />
      } @else if (loadFailed()) {
        <ea-error message="Les clés n’ont pas pu être chargées." (retry)="load()" />
      } @else {
        <ul class="docs" role="list">
          @for (k of active(); track k.id) {
            <li>
              <span class="docs__name">{{ k.prefix }}…</span>
              <span class="docs__meta">
                <strong>{{ k.name }}</strong> ·
                {{ k.kind === 'DEVICE' ? 'appareil' : 'personnelle' }} · créée le
                <ea-date [value]="k.createdAt ?? ''" mode="short" />
                @if (k.lastUsedAt) {
                  · utilisée <ea-date [value]="k.lastUsedAt" />
                }
                · expire le <ea-date [value]="k.expiresAt ?? ''" mode="short" />
                @if (k.monthlyBudgetMicroEur != null) {
                  · budget {{ money(k.monthlyBudgetMicroEur) }} / mois
                }
                @if (k.allowedRoutes?.length) {
                  · modèles : {{ k.allowedRoutes!.join(', ') }}
                }
              </span>
              @if (k.kind === 'PERSONAL') {
                <button
                  type="button"
                  class="btn btn--ghost btn--sm"
                  [disabled]="busy()"
                  (click)="regenerate(k)"
                >
                  Je ne retrouve plus ma clé
                </button>
                <button type="button" class="btn btn--ghost btn--sm" (click)="startEdit(k)">
                  Modifier
                </button>
              }
              <button type="button" class="btn btn--ghost btn--sm" (click)="revoking.set(k)">
                Révoquer
              </button>
            </li>
          } @empty {
            <li class="field__hint">Aucune clé active.</li>
          }
        </ul>
        @if (active().length) {
          <p class="field__hint">
            Les clés d’appareil sont gérées par l’application de bureau (renouvelées tous les 90
            jours) : rien à recopier.
          </p>
        }

        @if (editing(); as k) {
          <form class="form key-form" (submit)="saveEdit($event, k)" novalidate>
            <h3>Modifier « {{ k.name }} »</h3>
            <label class="field">
              <span class="field__label">Nom</span>
              <input
                class="input"
                maxlength="64"
                [value]="form().name"
                (input)="patch({ name: $any($event.target).value })"
              />
            </label>
            <label class="field">
              <span class="field__label">Budget mensuel propre (€, facultatif)</span>
              <input
                class="input"
                inputmode="decimal"
                [value]="form().budget"
                (input)="patch({ budget: $any($event.target).value })"
              />
            </label>
            <div class="secret-once__actions">
              <button class="btn btn--primary btn--sm" type="submit" [disabled]="busy()">
                Enregistrer
              </button>
              <button class="btn btn--ghost btn--sm" type="button" (click)="editing.set(null)">
                Annuler
              </button>
            </div>
          </form>
        } @else if (canCreate()) {
          <form class="form key-form" (submit)="create($event)" novalidate>
            <h3>Créer une clé</h3>
            <label class="field">
              <span class="field__label">Nom</span>
              <input
                class="input"
                maxlength="64"
                placeholder="Copilot — MacBook"
                [value]="form().name"
                (input)="patch({ name: $any($event.target).value })"
              />
            </label>
            <label class="field">
              <span class="field__label">Durée de validité</span>
              <select class="input" (change)="patch({ days: +$any($event.target).value })">
                <option value="30" [selected]="form().days === 30">30 jours</option>
                <option value="90" [selected]="form().days === 90">90 jours</option>
                <option value="365" [selected]="form().days === 365">1 an</option>
              </select>
            </label>
            <label class="field">
              <span class="field__label">Budget mensuel propre (€, facultatif)</span>
              <input
                class="input"
                inputmode="decimal"
                placeholder="Sans plafond propre"
                [value]="form().budget"
                (input)="patch({ budget: $any($event.target).value })"
              />
            </label>
            @if (models().length) {
              <fieldset class="field">
                <legend class="field__label">Modèles autorisés (aucun coché : tous)</legend>
                @for (m of models(); track m.id) {
                  <label class="check">
                    <input
                      type="checkbox"
                      [checked]="form().routes.includes(m.id ?? '')"
                      (change)="toggleRoute(m.id ?? '')"
                    />
                    <span>{{ m.displayName ?? m.id }} · {{ m.regionLabel }}</span>
                  </label>
                }
              </fieldset>
            }
            <div>
              <button class="btn btn--primary btn--sm" type="submit" [disabled]="busy()">
                <ea-icon name="key" [size]="14" /> Créer la clé
              </button>
            </div>
          </form>
        } @else {
          <ea-alert kind="info">
            Vous avez {{ maxKeys }} clés actives, le maximum : révoquez-en une pour en créer une
            autre.
          </ea-alert>
        }
      }
    }

    @if (revoking(); as k) {
      <ea-confirm-dialog
        [title]="'Révoquer « ' + k.name + ' » ?'"
        confirmLabel="Révoquer la clé"
        [open]="true"
        [busy]="busy()"
        (confirmed)="revoke(k)"
        (cancelled)="revoking.set(null)"
      >
        <p>
          @if (k.kind === 'DEVICE') {
            Cet appareil devra se reconnecter pour utiliser l’assistant.
          } @else {
            Copilot cessera de répondre avec cette clé, immédiatement.
          }
        </p>
      </ea-confirm-dialog>
    }
  `,
})
export class EaAiKeys implements OnInit {
  /** La configuration (B9) : modèles proposés et texte à copier. */
  readonly config = input<LlmClientConfig | null>(null);
  /** Une clé vient d'être créée (pour la section Copilot). */
  readonly created = output<void>();

  private readonly llm = inject(LlmApi);
  protected readonly maxKeys = MAX_ACTIVE_KEYS;
  protected readonly keys = signal<LlmApiKey[] | null>(null);
  protected readonly loadFailed = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly done = signal<string | null>(null);
  protected readonly shown = signal<Shown | null>(null);
  protected readonly revokeOld = signal(true);
  protected readonly revoking = signal<LlmApiKey | null>(null);
  protected readonly editing = signal<LlmApiKey | null>(null);
  protected readonly form = signal({
    name: '',
    days: 90 as 30 | 90 | 365,
    budget: '',
    routes: [] as string[],
  });

  protected readonly active = computed(() => activeKeys(this.keys() ?? [], Date.now()));
  protected readonly canCreate = computed(() => this.active().length < MAX_ACTIVE_KEYS);
  protected readonly models = computed(() => this.config()?.models ?? []);
  protected readonly money = (m: number) => moneyMicros(m);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loadFailed.set(false);
    this.llm.keys().subscribe({
      next: (list) => this.keys.set(list),
      error: () => {
        this.loadFailed.set(true);
        this.keys.set([]);
      },
    });
  }

  protected configText(key: string): string {
    return copilotConfigText(this.config(), key);
  }

  protected patch(
    p: Partial<{ name: string; days: 30 | 90 | 365; budget: string; routes: string[] }>,
  ): void {
    this.form.update((f) => ({ ...f, ...p }));
  }

  protected toggleRoute(id: string): void {
    const routes = this.form().routes;
    this.patch({ routes: routes.includes(id) ? routes.filter((r) => r !== id) : [...routes, id] });
  }

  protected create(event: Event): void {
    event.preventDefault();
    const f = this.form();
    const budget = eurosToMicros(f.budget);
    if (!f.name.trim() || Number.isNaN(budget)) {
      this.error.set(
        !f.name.trim()
          ? 'Donnez un nom à la clé (par exemple le poste où elle sert).'
          : 'Budget : un montant en euros, ou rien.',
      );
      return;
    }
    this.send(
      {
        name: f.name.trim(),
        expiresInDays: f.days,
        monthlyBudgetMicroEur: budget,
        allowedRoutes: f.routes.length ? f.routes : null,
      },
      null,
    );
  }

  protected regenerate(k: LlmApiKey): void {
    this.revokeOld.set(true);
    this.send(regenerateRequest(k), k);
  }

  private send(body: LlmKeyRequest, replaces: LlmApiKey | null): void {
    this.busy.set(true);
    this.error.set(null);
    this.done.set(null);
    this.llm.createKey(body).subscribe({
      next: (created) => {
        this.busy.set(false);
        this.shown.set({ created, replaces });
        this.form.set({ name: '', days: 90, budget: '', routes: [] });
        this.created.emit();
      },
      error: (err) => {
        this.busy.set(false);
        this.error.set(authErrorMessage(err));
      },
    });
  }

  /** Fermeture : la clé en clair est oubliée ; après une régénération, l'ancienne est révoquée si demandé. */
  protected closeShown(): void {
    const old = this.shown()?.replaces ?? null;
    this.shown.set(null);
    if (old && this.revokeOld()) {
      this.llm
        .revokeKey(old.id ?? '')
        .subscribe({ next: () => this.load(), error: () => this.load() });
      this.done.set(`Nouvelle clé créée ; l’ancienne « ${old.name} » est révoquée.`);
    } else {
      this.load();
    }
  }

  protected revoke(k: LlmApiKey): void {
    this.busy.set(true);
    this.llm.revokeKey(k.id ?? '').subscribe({
      next: () => {
        this.busy.set(false);
        this.revoking.set(null);
        this.done.set(`Clé « ${k.name} » révoquée.`);
        this.load();
      },
      error: (err) => {
        this.busy.set(false);
        this.revoking.set(null);
        this.error.set(authErrorMessage(err));
      },
    });
  }

  protected startEdit(k: LlmApiKey): void {
    this.editing.set(k);
    this.form.set({
      name: k.name ?? '',
      days: 90,
      budget:
        k.monthlyBudgetMicroEur != null
          ? String(k.monthlyBudgetMicroEur / 1_000_000).replace('.', ',')
          : '',
      routes: k.allowedRoutes ?? [],
    });
  }

  protected saveEdit(event: Event, k: LlmApiKey): void {
    event.preventDefault();
    const f = this.form();
    const budget = eurosToMicros(f.budget);
    if (!f.name.trim() || Number.isNaN(budget)) {
      this.error.set('Un nom, et un budget en euros (ou rien).');
      return;
    }
    this.busy.set(true);
    this.llm
      .updateKey(k.id ?? '', {
        name: f.name.trim(),
        monthlyBudgetMicroEur: budget,
        allowedRoutes: k.allowedRoutes ?? null,
      })
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.editing.set(null);
          this.form.set({ name: '', days: 90, budget: '', routes: [] });
          this.load();
        },
        error: (err) => {
          this.busy.set(false);
          this.error.set(authErrorMessage(err));
        },
      });
  }
}
