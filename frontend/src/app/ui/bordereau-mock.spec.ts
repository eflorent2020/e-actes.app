import { ApplicationRef } from '@angular/core';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { BordereauMock } from './pieces-mocks';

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

async function setup(reducedMotion = false): Promise<ComponentFixture<BordereauMock>> {
  vi.stubGlobal(
    'matchMedia',
    vi.fn().mockReturnValue({
      matches: reducedMotion,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }),
  );
  vi.stubGlobal('IntersectionObserver', IntersectionObserverStub);
  TestBed.configureTestingModule({ imports: [BordereauMock] });
  const fixture = TestBed.createComponent(BordereauMock);
  fixture.detectChanges();
  TestBed.inject(ApplicationRef).tick();
  await fixture.whenStable();
  return fixture;
}

const done = (fixture: ComponentFixture<BordereauMock>): boolean =>
  (fixture.componentInstance as unknown as { done: () => boolean }).done();

describe('BordereauMock — boucle lente', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    TestBed.resetTestingModule();
  });

  it('alterne Choisir / Bordereau toutes les 7 s', async () => {
    const fixture = await setup();
    expect(done(fixture)).toBe(false);
    expect(fixture.nativeElement.querySelector('.dialog')).not.toBeNull();
    await vi.advanceTimersByTimeAsync(7000);
    fixture.detectChanges();
    expect(done(fixture)).toBe(true);
    expect(fixture.nativeElement.querySelector('.bordereau')).not.toBeNull();
    await vi.advanceTimersByTimeAsync(7000);
    fixture.detectChanges();
    expect(done(fixture)).toBe(false);
  });

  it('clic : bascule immédiate, puis la boucle reprend après 25 s', async () => {
    const fixture = await setup();
    const [, bordereau] = fixture.nativeElement.querySelectorAll('.anon__switch button');
    bordereau.click();
    fixture.detectChanges();
    expect(done(fixture)).toBe(true);
    await vi.advanceTimersByTimeAsync(20000);
    fixture.detectChanges();
    expect(done(fixture)).toBe(true);
    await vi.advanceTimersByTimeAsync(13000);
    fixture.detectChanges();
    expect(done(fixture)).toBe(false);
  });

  it('prefers-reduced-motion : aucune boucle', async () => {
    const fixture = await setup(true);
    await vi.advanceTimersByTimeAsync(30000);
    fixture.detectChanges();
    expect(done(fixture)).toBe(false);
  });
});