import {
  DestroyRef,
  ElementRef,
  Signal,
  WritableSignal,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';

/**
 * Boucle lente et douce pour les démos à deux états (anonymisation, modèle/acte, choisir/bordereau).
 * Pensée pour ne pas capturer l’attention de force : 7 s par version (le temps de lire), fondu doux
 * de 650 ms plutôt qu’un remplacement sec, aucun mouvement périphérique.
 *
 * - ne tourne que si la figure est visible à l’écran (IntersectionObserver) et l’onglet actif ;
 * - pause au focus clavier (Tab) — pas au focus souris, qui resterait sur le bouton cliqué ;
 * - cède la main à l’utilisateur qui clique : bascule immédiate, puis reprend après 25 s sans
 *   interaction (un arrêt définitif ferait passer la démo pour cassée) ;
 * - le survol ne met PAS en pause : on observe la démo en la survolant ;
 * - `prefers-reduced-motion` désactive la boucle (les fondus sont coupés par la règle globale base.css) ;
 * - un bouton Pause / Lecture (ui/loop-toggle.ts) l'arrête jusqu'à nouvel ordre (WCAG 2.2.2).
 *
 * À appeler dans le contexte d’injection d’un composant (initialiseur de champ ou constructeur) :
 * `protected readonly loop = autoLoop(this.monEtat);`. afterNextRender ne s’exécute jamais côté
 * serveur : le pré-rendu reste statique.
 */
const DWELL_MS = 7000;
const FADE_MS = 650;
const RESUME_MS = 25000;

export interface AutoLoop {
  /** true pendant le fondu sortant (la bascule se fait au point invisible). */
  fading: Signal<boolean>;
  /** true quand la boucle tourne réellement (aria-live : off pendant la boucle, polite sinon). */
  looping: Signal<boolean>;
  /** pause au focus ; le composant le remet à false sur focusout. */
  focused: WritableSignal<boolean>;
  /** clic utilisateur : bascule immédiate + pause de courtoisie, puis reprise. */
  choose(value: boolean): void;
  /** focusin : ne met en pause qu’au focus clavier. */
  onFocusIn(): void;
  /** La boucle peut tourner ici (pas de réglage « réduire les animations ») : le bouton Pause / Lecture s'affiche. */
  autoplay: Signal<boolean>;
  /** Mise en pause par le visiteur (bouton), jusqu'à ce qu'il relance. */
  paused: Signal<boolean>;
  togglePause(): void;
}

export function autoLoop(state: WritableSignal<boolean>): AutoLoop {
  const el = inject(ElementRef);
  const destroyRef = inject(DestroyRef);

  const fading = signal(false);
  const focused = signal(false);
  const inView = signal(false);
  const docVisible = signal(true);
  const reducedMotion = signal(false);
  const held = signal(false);
  const autoPlaying = signal(false);
  const paused = signal(false);

  const canPlay = computed(
    () =>
      autoPlaying() &&
      inView() &&
      docVisible() &&
      !focused() &&
      !reducedMotion() &&
      !held() &&
      !paused(),
  );
  const looping = computed(() => canPlay());

  let timer: ReturnType<typeof setTimeout> | undefined;
  let holdTimer: ReturnType<typeof setTimeout> | undefined;
  let keyboardMode = false;

  const clearTimer = () => {
    if (timer !== undefined) {
      clearTimeout(timer);
      timer = undefined;
    }
  };
  const schedule = (delay: number) => {
    clearTimer();
    timer = setTimeout(() => fadeThenSwap(), delay);
  };
  const fadeThenSwap = () => {
    fading.set(true);
    timer = setTimeout(() => {
      state.update((value) => !value);
      fading.set(false);
      schedule(DWELL_MS - FADE_MS);
    }, FADE_MS);
  };
  const choose = (value: boolean) => {
    clearTimer();
    fading.set(false);
    state.set(value);
    held.set(true);
    if (holdTimer !== undefined) clearTimeout(holdTimer);
    holdTimer = setTimeout(() => held.set(false), RESUME_MS);
  };
  const onFocusIn = () => {
    focused.set(keyboardMode);
  };

  afterNextRender(() => {
    const media = window.matchMedia('(prefers-reduced-motion: reduce)');
    reducedMotion.set(media.matches);
    const onMedia = (event: MediaQueryListEvent) => reducedMotion.set(event.matches);
    media.addEventListener('change', onMedia);

    docVisible.set(!document.hidden);
    const onVisibility = () => docVisible.set(!document.hidden);
    document.addEventListener('visibilitychange', onVisibility);

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Tab') keyboardMode = true;
    };
    const onPointerDown = () => {
      keyboardMode = false;
    };
    document.addEventListener('keydown', onKeyDown);
    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('touchstart', onPointerDown);

    const observer = new IntersectionObserver(([entry]) => inView.set(entry.isIntersecting), {
      threshold: 0.25,
    });
    observer.observe(el.nativeElement);

    autoPlaying.set(!media.matches);

    destroyRef.onDestroy(() => {
      media.removeEventListener('change', onMedia);
      document.removeEventListener('visibilitychange', onVisibility);
      document.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('touchstart', onPointerDown);
      observer.disconnect();
    });
  });

  destroyRef.onDestroy(() => {
    clearTimer();
    if (holdTimer !== undefined) clearTimeout(holdTimer);
  });

  effect(() => {
    if (canPlay()) {
      schedule(DWELL_MS - FADE_MS);
    } else {
      clearTimer();
      fading.set(false);
    }
  });

  const autoplay = computed(() => autoPlaying() && !reducedMotion());
  const togglePause = () => {
    paused.update((p) => !p);
    held.set(false);
  };

  return { fading, looping, focused, choose, onFocusIn, autoplay, paused, togglePause };
}
