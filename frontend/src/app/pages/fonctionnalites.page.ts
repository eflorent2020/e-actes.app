import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { PageHero, SectionHead } from '../ui/page-hero';
import { ActeMock } from '../ui/acte-mock';
import { DocMock } from '../ui/doc-mock';
import { VaultMock } from '../ui/vault-mock';
import { ROUTES } from '../routes';

export const routeMeta: RouteMeta = {
  title: 'Fonctionnalités : dossiers, délais, modèles d’actes, export Word · e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Dossiers et procédures, pièces et bordereaux, délais des articles 641 et 642 du CPC, audiences, rappels, agenda, Outlook, correspondance IMAP, OCR, génération d’actes depuis vos modèles et mise en page avec le modèle Word du cabinet.',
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
  imports: [RouterLink, EaIcon, PageHero, SectionHead, VaultMock, ActeMock, DocMock],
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

    <!-- Modèles d'actes et mise en page ---------------------------------- -->
    <section id="modeles" class="band section" aria-labelledby="modeles-h">
      <div class="wrap">
        <ea-section-head
          headingId="modeles-h"
          eyebrow="Modèles d’actes et mise en page"
          text="Deux modèles, deux rôles. Le modèle d’acte donne le texte, rempli depuis les fiches du dossier. Le modèle de présentation, un fichier Word du cabinet, donne la mise en page."
        >
          Du modèle à l’acte, <em>de l’acte au Word</em>
        </ea-section-head>

        <ol class="chain" aria-label="De la fiche au document">
          @for (c of chain; track c.label; let last = $last) {
            <li>
              <span class="chip" [class.chip--brand]="last"
                ><ea-icon [name]="c.icon" [size]="14" /> {{ c.label }}</span
              >
            </li>
          }
        </ol>

        <div class="feature" style="margin-top: clamp(2rem, 4vw, 3rem)">
          <div>
            <p class="eyebrow">1 · Le modèle d’acte</p>
            <h3 class="feature__title">L’acte rédigé <em>en un clic</em></h3>
            <p class="lede">
              Ouvrez l’acte, cliquez sur la baguette, choisissez un modèle du cabinet : le corps de
              l’acte est rédigé avec l’identité du client et de la partie adverse.
            </p>
            <ul class="feature__points">
              @for (f of acte; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h4>{{ f.title }}</h4>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-acte-mock /></div>
        </div>

        <div class="feature feature--reverse" style="margin-top: clamp(3rem, 6vw, 4.5rem)">
          <div>
            <p class="eyebrow">2 · Le modèle de présentation</p>
            <h3 class="feature__title">Votre papier à en‑tête, <em>sans retouche</em></h3>
            <p class="lede">
              À l’export, l’acte prend la mise en page d’un fichier Word du cabinet : en-tête, pied
              de page, marges, polices et styles. Vous la changez dans Word, jamais dans le plugin.
            </p>
            <ul class="feature__points">
              @for (f of presentation; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h4>{{ f.title }}</h4>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-doc-mock /></div>
        </div>
      </div>
    </section>

    @for (g of groups; track g.id; let odd = $odd) {
      <section [id]="g.id" class="section" [class.band]="odd" [attr.aria-labelledby]="g.id + '-h'">
        <div class="wrap">
          <ea-section-head [headingId]="g.id + '-h'" [eyebrow]="g.eyebrow">{{
            g.title
          }}</ea-section-head>
          <div
            class="grid"
            [class.grid--2]="g.items.length === 4"
            [class.grid--3]="g.items.length !== 4"
          >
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

  protected readonly chain = [
    { icon: 'users', label: 'Fiches client et adverse' },
    { icon: 'contract', label: 'Modèle d’acte' },
    { icon: 'file', label: 'Acte (note Markdown)' },
    { icon: 'layers', label: 'Modèle de présentation .docx' },
    { icon: 'download', label: '(projet).docx · .pdf' },
  ];

  protected readonly acte = [
    {
      icon: 'wand',
      title: 'La baguette',
      text: 'Sur la note d’acte, ou la commande « Appliquer un modèle à l’acte ». Les propriétés de l’acte sont conservées ; vous confirmez avant que le corps soit remplacé.',
    },
    {
      icon: 'users',
      title: 'Les fiches du dossier',
      text: '<code>{{civilite}}</code>, <code>{{prenom}}</code>, <code>{{nom}}</code>, <code>{{ne_le}}</code>, domicile, naissance, profession, mariage, enfants… Les mêmes avec <code>adverse_</code> pour la partie adverse, plus l’avocat adverse et son barreau.',
    },
    {
      icon: 'calendar',
      title: 'Les accords et les dates',
      text: '« né le » ou « née le » selon la civilité ; dates écrites en toutes lettres (« 1er mars 1985 »).',
    },
    {
      icon: 'alert',
      title: 'Rien d’inventé',
      text: 'Une valeur absente de la fiche reste <code>{{…}}</code> dans l’acte, avec une notice. L’export le signale encore avant de produire le document.',
    },
    {
      icon: 'link',
      title: 'Vos modèles, vos notes',
      text: 'Un modèle est une note de <span class="path">60 Documentation/Modèles/Actes/</span>. Chaque modèle liste les actes qui en sont issus.',
    },
  ];

  protected readonly presentation = [
    {
      icon: 'layers',
      title: 'Un fichier Word du cabinet',
      text: 'Un <code>.docx</code> ou <code>.dotx</code> dans <span class="path">60 Documentation/Modèles/Présentations/</span> : en-tête complet en première page, allégé ensuite, pied de page, « Page X sur Y ». Un coffre neuf reçoit <code>Standard.docx</code>, à personnaliser.',
    },
    {
      icon: 'pen',
      title: 'Vos styles Word',
      text: 'Le premier titre centré prend le style Titre ; les autres titres, listes et tableaux prennent Titre 1, Titre 2… du modèle. Plusieurs présentations coexistent : conclusions, courrier, requête.',
    },
    {
      icon: 'file',
      title: 'Word ou PDF, en un clic',
      text: 'Deux icônes sur la note d’acte. Le PDF passe par Word ou LibreOffice s’ils sont installés, sinon par un rendu simplifié, annoncé avant l’export.',
    },
    {
      icon: 'shield',
      title: 'Un projet, jamais l’original',
      text: 'Le document s’appelle <code>&lt;acte&gt; (projet).docx</code>. Il ne remplace jamais la version déposée ou signifiée, et la note d’acte n’est pas modifiée.',
    },
  ];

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
      eyebrow: 'Courrier et pièces',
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
          icon: 'puzzle',
          title: 'Fichiers ouverts',
          text: 'Markdown et propriétés : vos dossiers restent lisibles sans le plugin, sans Obsidian, dans vingt ans.',
        },
      ],
    },
  ];
}
