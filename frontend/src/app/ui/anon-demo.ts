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
 * est visible à l’écran et l’onglet actif ; elle se met en pause au focus clavier (Tab)
 * — pas au focus souris, qui resterait sur le bouton cliqué — et cède la main à
 * l’utilisateur qui clique : bascule immédiate, puis la boucle reprend
 * après 25 s sans interaction (un arrêt définitif ferait passer la démo pour cassée).
 * Le survol ne met PAS en pause : on observe la démo en la survolant.
 * `prefers-reduced-motion` désactive la boucle et les fondus (règle globale base.css).
 */
const DWELL_MS = 7000;
const FADE_MS = 650;
/** Après un clic utilisateur, la boucle reprend après ce délai sans interaction. */
const RESUME_MS = 25000;

@Component({
  selector: 'ea-anon-demo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <figure
      class="console"
      aria-label="Démonstration : une note avant et après anonymisation"
      (focusin)="onFocusIn()"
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
        <span
          class="anon__switch"
          role="group"
          aria-label="Version affichée — alternance automatique ; cliquez pour choisir, la boucle reprend après 25 secondes"
        >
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
        [attr.aria-live]="looping() ? 'off' : 'polite'"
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
  protected readonly focused = signal(false);
  /** true quand la boucle tourne réellement (sert à aria-live : off pendant la boucle, polite sinon). */
  protected readonly looping = computed(() => this.canPlay());

  private readonly inView = signal(false);
  private readonly docVisible = signal(true);
  private readonly reducedMotion = signal(false);
  /** Pause temporaire après un clic utilisateur ; la boucle reprend à expiration. */
  private readonly held = signal(false);

  private readonly canPlay = computed(
    () =>
      this.autoPlaying() &&
      this.inView() &&
      this.docVisible() &&
      !this.focused() &&
      !this.reducedMotion() &&
      !this.held(),
  );

  private timer: ReturnType<typeof setTimeout> | undefined;
  private holdTimer: ReturnType<typeof setTimeout> | undefined;
  /** true après une touche Tab, false après un clic/tap : le focus souris ne doit pas mettre en pause. */
  private keyboardMode = false;
  private readonly el = inject(ElementRef);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    // afterNextRender ne s’exécute jamais côté serveur : le pré-rendu reste statique.
    afterNextRender(() => this.start());
    this.destroyRef.onDestroy(() => {
      this.clearTimer();
      if (this.holdTimer !== undefined) clearTimeout(this.holdTimer);
    });
    effect(() => {
      if (this.canPlay()) {
        this.schedule(DWELL_MS - FADE_MS);
      } else {
        this.clearTimer();
        this.fading.set(false);
      }
    });
  }

  /**
   * Clic utilisateur : bascule immédiate, la boucle cède la main puis reprend après
   * RESUME_MS sans interaction — la démo reste vivante au lieu de paraître cassée.
   */
  protected choose(value: boolean): void {
    this.clearTimer();
    this.fading.set(false);
    this.anonymised.set(value);
    this.held.set(true);
    if (this.holdTimer !== undefined) clearTimeout(this.holdTimer);
    this.holdTimer = setTimeout(() => this.held.set(false), RESUME_MS);
  }

  /** Pause uniquement au focus clavier : un clic souris laisse le focus sur le bouton, la boucle doit reprendre. */
  protected onFocusIn(): void {
    this.focused.set(this.keyboardMode);
  }

  private start(): void {
    const media = window.matchMedia('(prefers-reduced-motion: reduce)');
    this.reducedMotion.set(media.matches);
    const onMedia = (event: MediaQueryListEvent) => this.reducedMotion.set(event.matches);
    media.addEventListener('change', onMedia);

    this.docVisible.set(!document.hidden);
    const onVisibility = () => this.docVisible.set(!document.hidden);
    document.addEventListener('visibilitychange', onVisibility);

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Tab') this.keyboardMode = true;
    };
    const onPointerDown = () => {
      this.keyboardMode = false;
    };
    document.addEventListener('keydown', onKeyDown);
    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('touchstart', onPointerDown);

    const observer = new IntersectionObserver(
      ([entry]) => this.inView.set(entry.isIntersecting),
      { threshold: 0.25 },
    );
    observer.observe(this.el.nativeElement);

    this.autoPlaying.set(!media.matches);

    this.destroyRef.onDestroy(() => {
      media.removeEventListener('change', onMedia);
      document.removeEventListener('visibilitychange', onVisibility);
      document.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('touchstart', onPointerDown);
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
