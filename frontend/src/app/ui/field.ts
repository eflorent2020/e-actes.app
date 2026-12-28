import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { EaIcon } from './icon';
import { fieldErrorText, lengthOf, passwordStrength } from '../auth/validators';

/**
 * Un champ de formulaire des pages de compte : label, saisie, œil pour les mots de passe,
 * jauge de longueur (NIST : la longueur fait la force), erreur ou conseil sous le champ.
 * OnPush + FormControl : l'état du contrôle est miroité dans des signaux via `control.events`.
 */
@Component({
  selector: 'ea-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, EaIcon],
  // `id` est une entrée : sans ceci, l'hôte <ea-field id="email"> portait aussi l'attribut, l'identifiant était
  // en double et le libellé désignait l'hôte au lieu du champ (aucun nom accessible pour les lecteurs d'écran).
  host: { '[attr.id]': 'null' },
  template: `
    <div class="field">
      <div class="field__label">
        <label [for]="id()">{{ label() }}</label>
        @if (aside(); as link) {
          <a class="field__aside" [routerLink]="link.path">{{ link.label }}</a>
        }
      </div>
      <div class="input-wrap">
        <input
          class="input"
          [class.input--password]="type() === 'password'"
          [id]="id()"
          [type]="type() === 'password' && visible() ? 'text' : type()"
          [formControl]="control()"
          [autocomplete]="autocomplete()"
          [placeholder]="placeholder()"
          [attr.aria-invalid]="showError()"
          [attr.aria-describedby]="describedBy()"
        />
        @if (type() === 'password') {
          <button
            type="button"
            class="field__toggle"
            (click)="visible.set(!visible())"
            [attr.aria-pressed]="visible()"
            [attr.aria-label]="visible() ? 'Masquer le mot de passe' : 'Afficher le mot de passe'"
          >
            <ea-icon [name]="visible() ? 'eye-off' : 'eye'" [size]="18" />
          </button>
        }
      </div>
      @if (showStrength() && value()) {
        <div class="meter" [attr.data-level]="strength().level">
          <div class="meter__bars" aria-hidden="true"><i></i><i></i><i></i><i></i></div>
          <p class="meter__label">
            <span>{{ strength().label }}</span>
            <span>{{ length() }} / 128</span>
          </p>
        </div>
      }
      @if (errorText(); as message) {
        <p class="field__error" [id]="id() + '-error'">
          <ea-icon name="alert" [size]="14" /> {{ message }}
        </p>
      } @else if (hint()) {
        <p class="field__hint" [id]="id() + '-hint'">{{ hint() }}</p>
      }
    </div>
  `,
})
export class EaField implements OnInit {
  readonly label = input('');
  readonly control = input.required<FormControl<string>>();
  readonly type = input<'text' | 'email' | 'password'>('text');
  readonly id = input('field');
  readonly autocomplete = input('off');
  readonly placeholder = input('');
  readonly hint = input('');
  readonly showStrength = input(false);
  /** Lien discret à droite du label, ex. « Mot de passe oublié ? ». */
  readonly aside = input<{ label: string; path: string } | null>(null);

  protected readonly visible = signal(false);
  protected readonly value = signal('');
  protected readonly showError = signal(false);
  protected readonly errorText = signal<string | null>(null);

  protected readonly strength = computed(() => passwordStrength(this.value()));
  protected readonly length = computed(() => lengthOf(this.value()));
  protected readonly describedBy = computed(() => {
    if (this.errorText()) return `${this.id()}-error`;
    return this.hint() ? `${this.id()}-hint` : null;
  });

  private readonly destroyRef = inject(DestroyRef);

  ngOnInit(): void {
    const control = this.control();
    const sync = () => {
      this.value.set(control.value ?? '');
      this.showError.set(control.invalid && (control.touched || control.dirty));
      this.errorText.set(this.showError() ? fieldErrorText(control) : null);
    };
    sync();
    control.events.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(sync);
  }
}
