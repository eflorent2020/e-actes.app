import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { PageHero, SectionHead } from '../ui/page-hero';
import { VaultMock } from '../ui/vault-mock';
import { ROUTES } from '../routes';

export const routeMeta: RouteMeta = {
  title: 'Fonctionnalités : dossiers, pièces, délais, audiences, courrier · e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Dossiers et procédures, pièces et bordereaux, délais des articles 641 et 642 du CPC, audiences, rappels, agenda, Outlook, correspondance IMAP, modèles d’actes et OCR, dans Obsidian.',
    },
  ],
};

interface Group {
  id: string;
  eyebrow: string;
  title: string;
  items: { icon: string; title: string; text: string }[];
}

@Component({
  selector: 'ea-fonctionnalites',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon, PageHero, SectionHead, VaultMock],
  template: `
    <ea-page-hero eyebrow="Fonctionnalités">
      <span heading>La pratique du cabinet, <em>dans Obsidian</em></span>
      <span lede>
        Contentieux familial, conclusions, pièces et bordereaux, numéros RG, délais de procédure,
        audiences et correspondance. Le coffre est la seule source de vérité ; le plugin crée,
        contrôle et tient à jour.
      </span>
    </ea-page-hero>

    <section class="section">
      <div class="wrap">
        <div class="feature">
          <div>
            <p class="eyebrow">Un coffre, une arborescence</p>
            <h2 class="feature__title">Chaque dossier, <em>un dossier</em>.</h2>
            <p class="lede">
              Un dossier par affaire (« 2026-014 Client c. Adversaire »), plusieurs procédures par
              dossier, chacune avec son numéro RG : référé, fond, appel, exécution. Les actes sont
              rangés sous leur procédure.
            </p>
            <ul class="ticks" style="margin-top: 1.5rem">
              <li>
                <ea-icon name="check" [size]="18" />
                <span
                  >Au premier lancement, les dossiers système et les tableaux de bord sont créés
                  s’ils manquent. Rien d’existant n’est modifié.</span
                >
              </li>
              <li>
                <ea-icon name="check" [size]="18" />
                <span
                  >Chaque note est contrôlée par un schéma ; les anomalies s’affichent dans un
                  bandeau, avec une correction en un clic.</span
                >
              </li>
              <li>
                <ea-icon name="check" [size]="18" />
                <span
                  >Recherche de dossier, bouton « nouveau dossier », filtre « dossier ouvert » dans
                  l’explorateur.</span
                >
              </li>
            </ul>
          </div>
          <div class="feature__aside"><ea-vault-mock /></div>
        </div>
      </div>
    </section>

    @for (g of groups; track g.id; let odd = $odd) {
      <section [id]="g.id" class="section" [class.band]="!odd" [attr.aria-labelledby]="g.id + '-h'">
        <div class="wrap">
          <ea-section-head [headingId]="g.id + '-h'" [eyebrow]="g.eyebrow">{{
            g.title
          }}</ea-section-head>
          <div class="grid grid--3">
            @for (f of g.items; track f.title) {
              <article class="card">
                <div class="card__icon"><ea-icon [name]="f.icon" [size]="22" /></div>
                <h3>{{ f.title }}</h3>
                <p>{{ f.text }}</p>
              </article>
            }
          </div>
        </div>
      </section>
    }

    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Et l’IA ?</p>
            <h2>Tout cela devient <em>du contexte</em> pour l’assistant.</h2>
            <p class="lede" style="margin-top: 0.75rem">
              Parce que tout est note typée, l’assistant lit vos délais, bordereaux et procédures
              comme vous : sur une copie anonymisée.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.assistant">Le workflow IA</a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class FonctionnalitesPage {
  protected readonly ROUTES = ROUTES;

  protected readonly groups: Group[] = [
    {
      id: 'procedure',
      eyebrow: 'Procédure',
      title: 'Pièces, délais, audiences',
      items: [
        {
          icon: 'hash',
          title: 'Pièces et bordereaux',
          text: 'Les pièces appartiennent au dossier, sans numéro propre. Chaque bordereau les numérote ; un numéro communiqué n’est jamais réutilisé.',
        },
        {
          icon: 'clock',
          title: 'Délais de procédure',
          text: 'Une note par échéance, calculée depuis le catalogue de délais du cabinet, avec les jours fériés et les articles 641 et 642 du CPC. Marquée « à vérifier » jusqu’à confirmation.',
        },
        {
          icon: 'landmark',
          title: 'Audiences',
          text: 'Une note par audience. Chaque dossier affiche sa prochaine audience, son prochain délai et son plus ancien délai dépassé.',
        },
        {
          icon: 'radar',
          title: 'Tableaux de bord',
          text: 'Agenda, délais, audiences, retards, échéances en période d’alerte : des vues Obsidian Bases prêtes à l’emploi.',
        },
        {
          icon: 'seal',
          title: 'Audit du catalogue',
          text: 'Le plugin vérifie que la base légale de chaque délai du catalogue est toujours en vigueur sur Légifrance.',
        },
        {
          icon: 'book',
          title: 'Notes de jurisprudence',
          text: 'Une note par décision dans la documentation : résumé, textes appliqués, texte intégral et commentaires du cabinet.',
        },
      ],
    },
    {
      id: 'agenda',
      eyebrow: 'Rappels et agenda',
      title: 'Ne plus rien laisser passer',
      items: [
        {
          icon: 'bell',
          title: 'Rappels',
          text: 'Par défaut, la veille et le jour même pour un délai, la veille pour une audience. Un délai dépassé est rappelé chaque jour. Réglable.',
        },
        {
          icon: 'calendar',
          title: 'agenda.ics',
          text: 'Régénéré à chaque changement (RFC 5545), avec une alarme par rappel. À importer ou à suivre dans n’importe quel agenda, jusque sur votre téléphone.',
        },
        {
          icon: 'briefcase',
          title: 'Outlook (Windows)',
          text: 'Délais et audiences dans un calendrier Outlook dédié, synchronisé. Les dates se changent dans les notes, jamais dans le calendrier.',
        },
      ],
    },
    {
      id: 'courrier',
      eyebrow: 'Courrier et documents',
      title: 'De la boîte aux lettres à l’acte',
      items: [
        {
          icon: 'mail',
          title: 'Correspondance',
          text: 'Outlook ou tout serveur IMAP/SMTP. Import d’un dossier de messagerie, classement avec dossier suggéré, réponses dans le fil. Vous relisez, vous envoyez.',
        },
        {
          icon: 'inbox',
          title: 'Dépôt depuis le bureau',
          text: 'Déposez scans, PDF et photos dans « A classer e-actes » : chaque fichier devient une pièce datée, avec son empreinte SHA-256, puis numérisée.',
        },
        {
          icon: 'scan',
          title: 'OCR des pièces',
          text: 'Clic droit, Reconnaissance de texte, ou toutes les pièces d’un dossier. Le texte devient du Markdown cherchable. Les courriels .eml et .msg sont convertis en local.',
        },
        {
          icon: 'wand',
          title: 'Modèles d’actes',
          text: 'Des notes avec {{civilite}} {{prenom}} {{nom}}, {{adverse_nom}}… remplies depuis les fiches personnes, dates écrites en toutes lettres.',
        },
        {
          icon: 'file',
          title: 'Export Word et PDF',
          text: 'L’acte part en Word ou en PDF avec le modèle Word du cabinet (LibreOffice ou Word requis).',
        },
        {
          icon: 'puzzle',
          title: 'Fichiers ouverts',
          text: 'Markdown et propriétés : vos dossiers restent lisibles sans le plugin, sans Obsidian, dans vingt ans.',
        },
      ],
    },
  ];
}
