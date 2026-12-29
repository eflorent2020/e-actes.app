import { AsyncPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, DOCUMENT, Renderer2 } from '@angular/core';
import { Meta, Title } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import { injectContent, injectContentFiles } from '@analogjs/content';
import { injectParams, type RouteMeta } from '@analogjs/router';
import { tap } from 'rxjs';

import { EaIcon } from '../../ui/icon';
import { byReadingOrder, formatDate, guideJsonLd, type RessourceAttrs } from '../../content/ressources';
import { ROUTES, SITE_URL } from '../../routes';

export const routeMeta: RouteMeta = {
  title: 'Ressource · alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Guide alex-app.fr pour les avocats : Obsidian, le cabinet dans un coffre, l’assistant IA.',
    },
    { property: 'og:type', content: 'article' },
  ],
};

/**
 * Fiche de ressource. Le corps vient d'un fichier Markdown de `src/content/ressources`, rendu au
 * pré-rendu : la page statique contient le texte complet.
 */
@Component({
  selector: 'ea-ressource',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, AsyncPipe, EaIcon],
  template: `
    @if (file$ | async; as file) {
      @if (file.slug) {
        <article class="wrap wrap--narrow article">
          <header class="article__head">
            <nav aria-label="Fil d’Ariane">
              <ol class="breadcrumb">
                <li><a [routerLink]="ROUTES.accueil">Accueil</a></li>
                <li aria-hidden="true">/</li>
                <li><a [routerLink]="ROUTES.ressources">Ressources</a></li>
              </ol>
            </nav>
            <p class="res__meta">
              <span class="chip chip--sm chip--brand">{{ file.attributes.categorie }}</span>
              @if (file.attributes.lecture && !file.attributes.contrat) {
                <span>{{ file.attributes.lecture }} de lecture</span>
              }
              <span aria-hidden="true">·</span>
              <span>{{ formatDate(file.attributes.date) }}</span>
            </p>
            <h1>{{ file.attributes.title }}</h1>
            @if (file.attributes.description && !file.attributes.contrat) {
              <p class="lede">{{ file.attributes.description }}</p>
            }
          </header>

          <div class="prose" [innerHTML]="html(file.content)"></div>

          @if (!file.attributes.contrat) {
          <footer class="article__foot">
            @if (next(); as n) {
              <a class="article__next" [routerLink]="[ROUTES.ressources, n.slug]">
                <span>Guide suivant</span>
                {{ n.attributes.title }}
              </a>
            }
            <div class="cluster">
              <a class="btn btn--primary" [routerLink]="ROUTES.installation">
                Installer l’application <ea-icon name="arrow-right" [size]="16" />
              </a>
              <a class="btn btn--secondary" [routerLink]="ROUTES.ressources"
                >Toutes les ressources</a
              >
            </div>
          </footer>
          }
        </article>
      } @else {
        <div class="wrap section">
          <p class="eyebrow">Ressource introuvable</p>
          <h1>Ce guide n’existe pas à cette adresse.</h1>
          <p style="margin-top: 1.25rem">
            <a class="btn btn--primary" [routerLink]="ROUTES.ressources">
              <ea-icon name="arrow-left" [size]="16" /> Toutes les ressources
            </a>
          </p>
        </div>
      }
    }
  `,
})
export default class RessourcePage {
  protected readonly ROUTES = ROUTES;
  protected readonly formatDate = formatDate;

  private readonly params = injectParams();

  private readonly title = inject(Title);
  private readonly meta = inject(Meta);
  private readonly doc = inject(DOCUMENT);
  private readonly renderer = inject(Renderer2);

  /** Le titre et la description de la page viennent du frontmatter de la fiche. */
  protected readonly file$ = injectContent<RessourceAttrs>(
    { param: 'slug', subdirectory: 'ressources' },
    'Contenu indisponible.',
  ).pipe(
    tap((file) => {
      if (!file.attributes.title || !file.slug) return;
      const pageTitle = `${file.attributes.title} · alex-app.fr`;
      this.title.setTitle(pageTitle);
      const url = `${SITE_URL}${ROUTES.ressources}/${file.slug}`;
      this.meta.updateTag({ property: 'og:title', content: pageTitle });
      this.meta.updateTag({ property: 'og:url', content: url });
      this.meta.updateTag({ name: 'twitter:title', content: pageTitle });
      if (file.attributes.description) {
        this.meta.updateTag({ name: 'description', content: file.attributes.description });
        this.meta.updateTag({ property: 'og:description', content: file.attributes.description });
        this.meta.updateTag({ name: 'twitter:description', content: file.attributes.description });
      }
      this.setJsonLd(file.attributes, file.slug);
    }),
  );

  /** Article + BreadcrumbList dans la page pré-rendue ; réécrit (pas dupliqué) côté client. */
  private setJsonLd(attrs: RessourceAttrs, slug: string): void {
    let script = this.doc.querySelector('script[data-guide-json-ld]');
    if (!script) {
      script = this.renderer.createElement('script');
      script.setAttribute('type', 'application/ld+json');
      script.setAttribute('data-guide-json-ld', '');
      this.renderer.appendChild(this.doc.head, script);
    }
    script.textContent = JSON.stringify(guideJsonLd(attrs, slug));
  }

  private readonly all = [
    ...injectContentFiles<RessourceAttrs>((f) => f.filename.includes('/ressources/')),
  ].sort(byReadingOrder);

  /** Le guide suivant dans l'ordre de lecture conseillé. */
  protected readonly next = computed(() => {
    const i = this.all.findIndex((f) => f.slug === this.params()['slug']);
    return i >= 0 ? (this.all[i + 1] ?? null) : null;
  });

  protected html(content: unknown): string {
    return typeof content === 'string' ? content : '';
  }
}
