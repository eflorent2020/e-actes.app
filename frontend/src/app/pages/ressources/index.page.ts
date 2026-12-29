import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { injectContentFiles } from '@analogjs/content';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../../ui/icon';
import { PageHero } from '../../ui/page-hero';
import { LINKS } from '../../content/site';
import { byReadingOrder, formatDate, type RessourceAttrs } from '../../content/ressources';
import { pageMeta } from '../../content/page-meta';
import { ROUTES } from '../../routes';

const TITLE = 'Ressources : comprendre Obsidian et alex-app.fr · alex-app.fr';
const DESCRIPTION =
  'Guides pour les avocats qui découvrent Obsidian et alex-app.fr : ce qu’est Obsidian, comment le cabinet s’y organise, comment travailler avec l’assistant IA.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.ressources),
};

@Component({
  selector: 'ea-ressources',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon, PageHero],
  template: `
    <ea-page-hero eyebrow="Ressources">
      <span heading>Comprendre avant d’installer, <em>dans l’ordre</em></span>
      <span lede>
        Des guides écrits pour des avocats, pas pour des informaticiens. On commence par l’outil sur
        lequel tout repose : Obsidian.
      </span>
    </ea-page-hero>

    <section class="section">
      <div class="wrap">
        <div class="grid grid--sidebar grid--sidebar--reverse">
          <ol class="res-list">
            @for (item of items; track item.slug; let i = $index) {
              <li>
                <article class="card card--hover res">
                  <p class="res__meta">
                    <span class="res__num">{{ pad(i + 1) }}</span>
                    <span class="chip chip--sm chip--brand">{{ item.attributes.categorie }}</span>
                    @if (item.attributes.lecture) {
                      <span>{{ item.attributes.lecture }} de lecture</span>
                    }
                    <span aria-hidden="true">·</span>
                    <span>{{ formatDate(item.attributes.date) }}</span>
                  </p>
                  <h2 class="res__title">
                    <a [routerLink]="[ROUTES.ressources, item.slug]">{{ item.attributes.title }}</a>
                  </h2>
                  <p class="res__desc">{{ item.attributes.description }}</p>
                  <p>
                    <a class="textlink" [routerLink]="[ROUTES.ressources, item.slug]">
                      Lire le guide <ea-icon name="arrow-right" [size]="15" />
                    </a>
                  </p>
                </article>
              </li>
            }
          </ol>

          <aside class="sticky-side stack">
            <article class="card card--accent">
              <h3>Ensuite</h3>
              <ul class="anchor-list">
                <li>
                  <a [routerLink]="ROUTES.installation"
                    ><ea-icon name="download" [size]="15" /> Installer l’application</a
                  >
                </li>
                <li>
                  <a [routerLink]="ROUTES.assistant"
                    ><ea-icon name="spark" [size]="15" /> Le workflow assistant IA</a
                  >
                </li>
                <li>
                  <a [routerLink]="ROUTES.securite"
                    ><ea-icon name="shield" [size]="15" /> Sécurité et secret</a
                  >
                </li>
              </ul>
            </article>
            <article class="card">
              <h3>Une question ?</h3>
              <p>
                Un sujet que ces guides ne couvrent pas :
                <a [href]="'mailto:' + links.mail.contact">{{ links.mail.contact }}</a>.
              </p>
            </article>
          </aside>
        </div>
      </div>
    </section>
  `,
})
export default class RessourcesPage {
  protected readonly ROUTES = ROUTES;
  protected readonly links = LINKS;
  protected readonly formatDate = formatDate;

  protected readonly items = [
    ...injectContentFiles<RessourceAttrs>((f) => f.filename.includes('/ressources/')),
  ].sort(byReadingOrder);

  protected pad(n: number): string {
    return String(n).padStart(2, '0');
  }
}
