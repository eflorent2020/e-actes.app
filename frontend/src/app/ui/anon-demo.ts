import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';

import { EaIcon } from './icon';

/** Un morceau de la note : texte courant, nom de personne (remplacé) ou donnée conservée (lisible). */
type Segment = { text: string } | { real: string; token: string } | { kept: string };

/**
 * Démonstration de l’anonymisation, sur un extrait fictif de conclusions JAF. Les remplacements suivent
 * la règle du plugin : seuls les noms de personnes deviennent des jetons stables (initiales + rang),
 * les dates, montants et juridictions restent lisibles.
 */
const NOTE: Segment[] = [
  { text: 'Par jugement du ' },
  { kept: '12 mars 2025' },
  { text: ', le juge aux affaires familiales du ' },
  { kept: 'tribunal judiciaire de Lyon' },
  { text: ' a fixé la résidence de l’enfant chez Mme ' },
  { real: 'Claire MARTIN', token: 'CMA_1' },
  { text: '. M. ' },
  { real: 'Jean DUPONT', token: 'JDU_1' },
  { text: ' verse une contribution de ' },
  { kept: '350 €' },
  { text: ' par mois. Depuis septembre, ' },
  { real: 'Jean DUPONT', token: 'JDU_1' },
  { text: ' n’exerce plus son droit de visite ; Mme ' },
  { real: 'Claire MARTIN', token: 'CMA_1' },
  { text: ' sollicite la révision de la pension (RG ' },
  { kept: '25/04812' },
  { text: ').' },
];

/**
 * Rythme de la boucle automatique, pensé pour ne pas capturer l’attention de force :
 * 7 s par version (le temps de lire le paragraphe), fondu doux de 650 ms plutôt qu’un
 * remplacement sec, et aucun mouvement peripheral. La boucle ne tourne que si la figure
 * est visible à l’écran et l’onglet actif ; elle se met en pause au survol ou au focus,
 * et s’arrête définitivement dès que l’utilisateur clique : il garde la main.
 * `prefers-reduced-motion` désactive la boucle et les fondus (règle globale base.css).
 */
const DWELL_MS = 7000;
const FADE_MS = 650;

@Component({
  selector: 'ea-anon-demo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <figure
      class="console"
      aria-label="Démonstration : une note avant et après anonymisation"
      (mouseenter)="hovered.set(true)"
      (mouseleave)="hovered.set(false)"
      (focusin)="focused.set(true)"
      (focusout)="focused.set(false)"
    >
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">
          {{
            anonymised()
              ? 'Bac à sable/2026-014/Conclusions.md'
              : '2026-014 Martin c. Dupont/Conclusions.md'
          }}
        </span>
        <span class="anon__switch" role="group" aria-label="Version affichée">
          <button type="button" [attr.aria-pressed]="!anonymised()" (click)="choose(false)">
            Original
          </button>
          <button type="button" [attr.aria-pressed]="anonymised()" (click)="choose(true)">
            Copie anonymisée
          </button>
        </span>
      </div>

      <!-- Texte courant dans un ng-container : Angular retire alors les blancs du gabarit, pas d’espace avant la ponctuation. -->
      <!-- aria-live coupé pendant la boucle : un lecteur d’écran ne doit pas être interrompu toutes les 7 s. -->
      <p
        class="anon__text"
        [class.is-fading]="fading()"
        [attr.aria-live]="autoPlaying() ? 'off' : 'polite'"
      >
        @for (seg of note; track $index) {
          @if ('real' in seg) {
            <mark [class.is-real]="!anonymised()" [class.is-token]="anonymised()">{{
              anonymised() ? seg.token : seg.real
            }}</mark>
          } @else if ('kept' in seg) {
            <span class="kept">{{ seg.kept }}</span>
          } @else {
            <ng-container>{{ seg.text }}</ng-container>
          }
        }
      </p>

      <div class="anon__legend">
        <span><i style="background: var(--real)"></i>Nom de personne</span>
        <span
          ><i style="background: var(--token)"></i>Jeton stable, identique dans tout le
          dossier</span
        >
        <span
          ><i style="background: var(--ok)"></i>Reste lisible : dates, montants, juridiction, n°
          RG</span
        >
      </div>
      <!-- Toujours dans le flux (opacity/visibility) : la légende ne décale jamais la mise en page. -->
      <figcaption class="anon__dict" [class.is-off]="!anonymised()" [attr.aria-hidden]="!anonymised()">
        <ea-icon name="lock" [size]="14" />
        <span
          >Dictionnaire de ré-identification chiffré par mot de passe, rangé avec la copie.</span
        >
      </figcaption>
    </figure>
  `,
})
export class AnonDemo {
  protected readonly note = NOTE;
  protected readonly anonymised = signal(true);
  protected readonly fading = signal(false);
  protected readonly autoPlaying = signal(false);
  protected readonly hovered = signal(false);
  protected readonly focused = signal(false);

  private readonly inView = signal(false);
  private readonly docVisible = signal(true);
  private readonly reducedMotion = signal(false);

  private readonly canPlay = computed(
    () =>
      this.autoPlaying() &&
      this.inView() &&
      this.docVisible() &&
      !this.hovered() &&
      !this.focused() &&
      !this.reducedMotion(),
  );

  private timer: ReturnType<typeof setTimeout> | undefined;
  private readonly el = inject(ElementRef);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    // afterNextRender ne s’exécute jamais côté serveur : le pré-rendu reste statique.
    afterNextRender(() => this.start());
    this.destroyRef.onDestroy(() => this.clearTimer());
    effect(() => {
      if (this.canPlay()) {
        this.schedule(DWELL_MS - FADE_MS);
      } else {
        this.clearTimer();
        this.fading.set(false);
      }
    });
  }

  /** Clic utilisateur : bascule immédiate et arrêt définitif de la boucle, l’utilisateur garde la main. */
  protected choose(value: boolean): void {
    this.autoPlaying.set(false);
    this.clearTimer();
    this.fading.set(false);
    this.anonymised.set(value);
  }

  private start(): void {
    const media = window.matchMedia('(prefers-reduced-motion: reduce)');
    this.reducedMotion.set(media.matches);
    const onMedia = (event: MediaQueryListEvent) => this.reducedMotion.set(event.matches);
    media.addEventListener('change', onMedia);

    this.docVisible.set(!document.hidden);
    const onVisibility = () => this.docVisible.set(!document.hidden);
    document.addEventListener('visibilitychange', onVisibility);

    const observer = new IntersectionObserver(
      ([entry]) => this.inView.set(entry.isIntersecting),
      { threshold: 0.25 },
    );
    observer.observe(this.el.nativeElement);

    this.autoPlaying.set(!media.matches);

    this.destroyRef.onDestroy(() => {
      media.removeEventListener('change', onMedia);
      document.removeEventListener('visibilitychange', onVisibility);
      observer.disconnect();
    });
  }

  private schedule(delay: number): void {
    this.clearTimer();
    this.timer = setTimeout(() => this.fadeThenSwap(), delay);
  }

  /** Fondu sortant, bascule au point invisible, fondu entrant : jamais de remplacement sec. */
  private fadeThenSwap(): void {
    this.fading.set(true);
    this.timer = setTimeout(() => {
      this.anonymised.update((value) => !value);
      this.fading.set(false);
      this.schedule(DWELL_MS - FADE_MS);
    }, FADE_MS);
  }

  private clearTimer(): void {
    if (this.timer !== undefined) {
      clearTimeout(this.timer);
      this.timer = undefined;
    }
  }
}