import { ApplicationRef } from '@angular/core';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ActeMock } from './acte-mock';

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

async function setup(reducedMotion = false): Promise<ComponentFixture<ActeMock>> {
  vi.stubGlobal(
    'matchMedia',
    vi.fn().mockReturnValue({
      matches: reducedMotion,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }),
  );
  vi.stubGlobal('IntersectionObserver', IntersectionObserverStub);
  TestBed.configureTestingModule({ imports: [ActeMock] });
  const fixture = TestBed.createComponent(ActeMock);
  fixture.detectChanges();
  TestBed.inject(ApplicationRef).tick();
  await fixture.whenStable();
  return fixture;
}

const generated = (fixture: ComponentFixture<ActeMock>): boolean =>
  (fixture.componentInstance as unknown as { generated: () => boolean }).generated();

describe('ActeMock — boucle lente', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    TestBed.resetTestingModule();
  });

  it('alterne Modèle / Acte généré toutes les 7 s', async () => {
    const fixture = await setup();
    expect(generated(fixture)).toBe(true);
    await vi.advanceTimersByTimeAsync(7000);
    fixture.detectChanges();
    expect(generated(fixture)).toBe(false);
    await vi.advanceTimersByTimeAsync(7000);
    fixture.detectChanges();
    expect(generated(fixture)).toBe(true);
  });

  it('clic : bascule immédiate, puis la boucle reprend après 25 s', async () => {
    const fixture = await setup();
    const [modele] = fixture.nativeElement.querySelectorAll('.anon__switch button');
    modele.click();
    fixture.detectChanges();
    expect(generated(fixture)).toBe(false);
    await vi.advanceTimersByTimeAsync(20000);
    fixture.detectChanges();
    expect(generated(fixture)).toBe(false);
    await vi.advanceTimersByTimeAsync(13000);
    fixture.detectChanges();
    expect(generated(fixture)).toBe(true);
  });

  it('prefers-reduced-motion : aucune boucle', async () => {
    const fixture = await setup(true);
    await vi.advanceTimersByTimeAsync(30000);
    fixture.detectChanges();
    expect(generated(fixture)).toBe(true);
  });
});