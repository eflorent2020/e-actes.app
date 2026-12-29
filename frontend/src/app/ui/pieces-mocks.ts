import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';

import { autoLoop } from './auto-loop';
import { EaLoopToggle } from './loop-toggle';
import { EaIcon } from './icon';

/**
 * Maquettes des pièces et du courrier, d'après le guide utilisateur du plugin. Données fictives.
 *   - ea-classer-mock : « Classer dans un dossier… » d'un courriel importé (dossier suggéré, pièces jointes cochées) ;
 *   - ea-bordereau-mock : « Communiquer des pièces… » (numéros verrouillés, nouvelles pièces à la suite) ;
 *   - ea-mail-mock : un courriel sortant préparé dans le dossier.
 */

@Component({
  selector: 'ea-classer-mock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <figure
      class="console"
      aria-label="Classer un courriel importé dans un dossier (données fictives)"
    >
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">A classer/2026-12-16 ← martin@avoca… - Conclusions</span>
      </div>
      <div class="dialog">
        <p class="dialog__title">Classer dans un dossier…</p>
        <div class="dialog__field">
          <span class="dialog__label">Dossier</span>
          <span class="dialog__select">
            <span>★ 2026-014 Martin c. Dupont</span
            ><small>expéditeur reconnu : avocat adverse</small>
          </span>
        </div>
        <span class="dialog__label">Pièces jointes à verser au dossier</span>
        <ul class="dialog__list">
          @for (a of attachments; track a.name) {
            <li [class.is-off]="!a.on">
              <span class="box" [class.is-on]="a.on" aria-hidden="true">
                @if (a.on) {
                  <ea-icon name="check" [size]="12" [stroke]="2.4" />
                }
              </span>
              <span class="dialog__name">{{ a.name }}</span>
              @if (a.on) {
                <span class="chip chip--sm" [class.chip--brand]="a.side === 'Pièce adverse'">{{
                  a.side
                }}</span>
              }
            </li>
          }
        </ul>
      </div>
      <figcaption class="anon__dict">
        <ea-icon name="hash" [size]="14" />
        <span
          >Chaque pièce : date, métadonnées, empreinte SHA-256, texte reconnu. Le courriel va dans
          Correspondance/.</span
        >
      </figcaption>
    </figure>
  `,
})
export class ClasserMock {
  protected readonly attachments = [
    { name: 'Conclusions adverses n°2.pdf', on: true, side: 'Pièce adverse' },
    { name: 'Pièce 7 - Attestation.pdf', on: true, side: 'Pièce adverse' },
    { name: 'image001.png', on: false, side: '' },
  ];
}

interface Row {
  num: number | null;
  name: string;
  locked: boolean;
}

@Component({
  selector: 'ea-bordereau-mock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon, EaLoopToggle],
  template: `
    <figure
      class="console"
      aria-label="Communiquer des pièces : le bordereau d’un acte (données fictives)"
      (focusin)="loop.onFocusIn()"
      (focusout)="loop.focused.set(false)"
    >
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">Conclusions n°2/Bordereau des pièces.md</span>
        <span class="demo__controls">
          <span
            class="anon__switch"
            role="group"
            aria-label="Étape affichée — alternance automatique ; cliquez pour choisir, la boucle reprend après 25 secondes"
          >
            <button type="button" [attr.aria-pressed]="!done()" (click)="loop.choose(false)">
              Choisir
            </button>
            <button type="button" [attr.aria-pressed]="done()" (click)="loop.choose(true)">
              Bordereau
            </button>
          </span>
          <ea-loop-toggle [loop]="loop" />
        </span>
      </div>

      <div
        class="mock-fade"
        [class.is-fading]="loop.fading()"
        [attr.aria-live]="loop.looping() ? 'off' : 'polite'"
      >
      @if (!done()) {
        <div class="dialog">
          <p class="dialog__title">Communiquer des pièces…</p>
          <p class="dialog__hint">
            Numérotation de nos actes dans la procédure « JAF fond 25/04812 » : 3 pièces déjà
            numérotées, jusqu’au n° 3. Une pièce déjà communiquée garde son numéro.
          </p>
          <ul class="dialog__list">
            @for (r of rows; track r.name) {
              <li>
                <span class="box is-on" aria-hidden="true"
                  ><ea-icon name="check" [size]="12" [stroke]="2.4"
                /></span>
                <span class="dialog__name">
                  {{ r.name }}
                  @if (r.locked) {
                    <small>Déjà communiquée : n° {{ r.num }} (verrouillé)</small>
                  }
                </span>
                @if (r.locked) {
                  <ea-icon name="lock" [size]="14" class="dialog__lock" />
                }
              </li>
            }
          </ul>
        </div>
      } @else {
        <div class="vault__note">
          <p class="vault__title">Pièces</p>
          <table class="bordereau">
            <thead>
              <tr>
                <th scope="col">N°</th>
                <th scope="col">Pièce</th>
              </tr>
            </thead>
            <tbody>
              @for (r of numbered(); track r.name) {
                <tr [class.is-new]="!r.locked">
                  <td>{{ pad(r.num) }}</td>
                  <td>
                    {{ r.name }}
                    @if (!r.locked) {
                      <span class="chip chip--sm chip--ok">nouvelle</span>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
      </div>

      <figcaption class="anon__dict">
        <ea-icon name="shield" [size]="14" />
        <span
          >Un numéro communiqué n’est jamais réattribué. Nos pièces et celles de l’adversaire ont
          chacune leur suite.</span
        >
      </figcaption>
    </figure>
  `,
})
export class BordereauMock {
  protected readonly done = signal(false);
  protected readonly loop = autoLoop(this.done);
  protected readonly rows: Row[] = [
    { num: 1, name: 'Livret de famille', locked: true },
    { num: 2, name: 'Jugement de divorce du 12 mars 2025', locked: true },
    { num: 3, name: 'Avis d’imposition 2025', locked: true },
    { num: null, name: 'Attestation de l’employeur', locked: false },
    { num: null, name: 'Relevés CAF 2026', locked: false },
  ];
  protected readonly numbered = computed(() => {
    let next = Math.max(...this.rows.map((r) => r.num ?? 0));
    return this.rows.map((r) => ({ ...r, num: r.num ?? ++next }));
  });
  protected pad(n: number | null): string {
    return String(n ?? 0).padStart(2, '0');
  }
}

@Component({
  selector: 'ea-mail-mock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <figure
      class="console"
      aria-label="Un courriel sortant préparé dans le dossier (données fictives)"
    >
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url"
          >Correspondance/2026-12-18 → durand@avoca… - RE: Conclusions</span
        >
      </div>
      <div class="vault__note">
        <div class="cluster" style="gap: 0.5rem">
          <span class="chip chip--sm chip--accent">non envoyé</span>
          <span class="mailmock__send"><ea-icon name="arrow-up-right" [size]="14" /> Envoyer</span>
        </div>
        <dl class="props">
          <dt>destinataires</dt>
          <dd>[[Paul DURAND]]</dd>
          <dt>acte</dt>
          <dd>[[Conclusions n°2]]</dd>
          <dt>en_reponse_a</dt>
          <dd>[[2026-12-16 ← martin@avoca… - Conclusions]]</dd>
        </dl>
        <div class="vault__body">
          <p><strong>## Objet</strong></p>
          <p>RE: 2026-014 · RG 25/04812 · Conclusions n°2</p>
          <p style="margin-top: 0.5rem"><strong>## Message</strong></p>
          <p>
            Mon cher confrère, je vous prie de trouver ci-joint mes conclusions n°2 et les pièces 4
            et 5…
          </p>
        </div>
        <ul class="chips">
          @for (f of files; track f) {
            <li>
              <span class="chip chip--sm chip--dark"
                ><ea-icon name="file" [size]="12" /> {{ f }}</span
              >
            </li>
          }
        </ul>
      </div>
    </figure>
  `,
})
export class MailMock {
  protected readonly files = [
    'Conclusions n°2.pdf',
    'Attestation de l’employeur.pdf',
    'Relevés CAF 2026.pdf',
  ];
}
