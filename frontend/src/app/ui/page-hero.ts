import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { linkifyBrand } from './link';

/** En-tête des pages intérieures. Le titre accepte un `<em>` projeté pour l’accent serif. */
@Component({
  selector: 'ea-page-hero',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <section class="page-hero">
      <div class="wrap">
        <div class="page-hero__head">
          @if (parent(); as p) {
            <nav aria-label="Fil d’Ariane">
              <ol class="breadcrumb">
                <li><a routerLink="/">Accueil</a></li>
                <li aria-hidden="true">/</li>
                <li>
                  <a [routerLink]="p.path">{{ p.label }}</a>
                </li>
              </ol>
            </nav>
          }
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
  /** Page parente, pour le fil d’Ariane d’une sous-page. */
  readonly parent = input<{ label: string; path: string } | null>(null);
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
      @if (linkify()) {
        <p [innerHTML]="linkifyBrand(text())"></p>
      } @else {
        <p>{{ text() }}</p>
      }
    }
  `,
})
export class SectionHead {
  readonly eyebrow = input('');
  readonly text = input('');
  readonly headingId = input<string | null>(null);
  readonly center = input(false);
  /** true : les mentions alex-app.fr / mcp.alex-app.fr du chapô deviennent des liens. */
  readonly linkify = input(false);
  protected readonly linkifyBrand = linkifyBrand;
}
