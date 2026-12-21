import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** En-tête des pages intérieures. Le titre accepte un `<em>` projeté pour l’accent serif. */
@Component({
  selector: 'ea-page-hero',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="page-hero">
      <div class="wrap">
        <div class="page-hero__head">
          <p class="eyebrow">{{ eyebrow() }}</p>
          <h1><ng-content select="[heading]" /></h1>
          <p class="lede"><ng-content select="[lede]" /></p>
        </div>
      </div>
    </section>
  `,
})
export class PageHero {
  readonly eyebrow = input.required<string>();
}

/** Tête de section : sur-titre, titre, chapô. */
@Component({
  selector: 'ea-section-head',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'section__head', '[class.section__head--center]': 'center()' },
  template: `
    @if (eyebrow()) {
      <p class="eyebrow">{{ eyebrow() }}</p>
    }
    <h2 [id]="headingId()"><ng-content /></h2>
    @if (text()) {
      <p>{{ text() }}</p>
    }
  `,
})
export class SectionHead {
  readonly eyebrow = input('');
  readonly text = input('');
  readonly headingId = input<string | null>(null);
  readonly center = input(false);
}
