import { ApplicationRef } from '@angular/core';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AnonDemo } from './anon-demo';

/** jsdom n’a ni IntersectionObserver ni matchMedia : on les remplace pour piloter la boucle. */
class IntersectionObserverStub {
  constructor(private readonly callback: IntersectionObserverCallback) {}
  observe(): void {
    this.callback(
      [{ isIntersecting: true } as IntersectionObserverEntry],
      this as unknown as IntersectionObserver,
    );
  }
  unobserve(): void {}
  disconnect(): void {}
  takeRecords(): IntersectionObserverEntry[] {
    return [];
  }
  readonly root = null;
  readonly rootMargin = '';
  readonly thresholds: number[] = [];
}

function stubEnvironment(reducedMotion: boolean): void {
  vi.stubGlobal(
    'matchMedia',
    vi.fn().mockReturnValue({
      matches: reducedMotion,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }),
  );
  vi.stubGlobal('IntersectionObserver', IntersectionObserverStub);
}

async function setup(reducedMotion = false): Promise<ComponentFixture<AnonDemo>> {
  stubEnvironment(reducedMotion);
  TestBed.configureTestingModule({ imports: [AnonDemo] });
  const fixture = TestBed.createComponent(AnonDemo);
  fixture.detectChanges();
  // afterNextRender + effects : on laisse le scheduler Angular flusher.
  TestBed.inject(ApplicationRef).tick();
  await fixture.whenStable();
  return fixture;
}

function anonymised(fixture: ComponentFixture<AnonDemo>): boolean {
  return (fixture.componentInstance as unknown as { anonymised: () => boolean }).anonymised();
}

describe('AnonDemo — boucle lente', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    TestBed.resetTestingModule();
  });

  it('démarre sur la copie anonymisée puis alterne toutes les 7 s', async () => {
    const fixture = await setup();
    expect(anonymised(fixture)).toBe(true);

    await vi.advanceTimersByTimeAsync(7000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(false);
    expect(fixture.nativeElement.querySelector('mark').textContent).toContain('Claire MARTIN');

    await vi.advanceTimersByTimeAsync(7000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(true);
    expect(fixture.nativeElement.querySelector('mark').textContent).toContain('CMA_1');
  });

  it('le clic rend la main : bascule immédiate, puis la boucle reprend après 25 s', async () => {
    const fixture = await setup();
    const [original] = fixture.nativeElement.querySelectorAll('.anon__switch button');
    original.click();
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(false);

    // pendant la pause de 25 s, rien ne bouge
    await vi.advanceTimersByTimeAsync(20000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(false);

    // la pause expire à 25 s, la boucle repart (bascule ~6,4 s plus tard, + marge)
    await vi.advanceTimersByTimeAsync(13000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(true);
  });

  it('le survol ne met pas la boucle en pause : on observe la démo en la survolant', async () => {
    const fixture = await setup();
    const figure = fixture.nativeElement.querySelector('figure');
    figure.dispatchEvent(new Event('mouseenter'));
    fixture.detectChanges();

    await vi.advanceTimersByTimeAsync(7000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(false);
  });

  it('pause au focus clavier, reprise quand le focus sort', async () => {
    const fixture = await setup();
    const figure = fixture.nativeElement.querySelector('figure');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab' }));
    figure.dispatchEvent(new Event('focusin'));
    fixture.detectChanges();

    await vi.advanceTimersByTimeAsync(30000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(true);

    figure.dispatchEvent(new Event('focusout'));
    fixture.detectChanges();
    await vi.advanceTimersByTimeAsync(7000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(false);
  });

  it('le focus souris (clic) ne met pas en pause : seul le délai de reprise s’applique', async () => {
    const fixture = await setup();
    const figure = fixture.nativeElement.querySelector('figure');
    const [original] = fixture.nativeElement.querySelectorAll('.anon__switch button');
    document.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    original.click();
    figure.dispatchEvent(new Event('focusin'));
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(false);

    // focus souris : pas de pause focus ; la boucle reprend après les 25 s de courtoisie
    await vi.advanceTimersByTimeAsync(33000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(true);
  });

  it('prefers-reduced-motion : aucune boucle, la copie anonymisée reste affichée', async () => {
    const fixture = await setup(true);
    await vi.advanceTimersByTimeAsync(60000);
    fixture.detectChanges();
    expect(anonymised(fixture)).toBe(true);
  });

  it('la légende chiffrée reste dans le flux pour ne pas décaler la page', async () => {
    const fixture = await setup();
    const dict = fixture.nativeElement.querySelector('.anon__dict');
    expect(dict).not.toBeNull();
    expect(dict.classList.contains('is-off')).toBe(false);

    const [original] = fixture.nativeElement.querySelectorAll('.anon__switch button');
    original.click();
    fixture.detectChanges();
    expect(dict.classList.contains('is-off')).toBe(true);
    expect(dict.getAttribute('aria-hidden')).toBe('true');
  });
});
