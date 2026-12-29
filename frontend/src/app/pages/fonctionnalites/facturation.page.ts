import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { InvoiceMock, TimeMock } from '../../ui/billing-mocks';
import { EaIcon } from '../../ui/icon';
import { PageHero, SectionHead } from '../../ui/page-hero';
import { pageMeta } from '../../content/page-meta';
import { ROUTES } from '../../routes';

const TITLE = 'Temps passé, facturation électronique et règlements · alex-app.fr';
const DESCRIPTION =
  'Temps passé, factures Factur-X numérotées sans trou et inaltérables, avoirs, provisions, règlements, relances et livre des recettes, dans le dossier.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.facturation),
};

interface Point {
  icon: string;
  title: string;
  text: string;
}

/**
 * Facturation : d'après le CHANGELOG du plugin (« À venir », étapes 1 à 5) et son schéma. Tout ce qui est
 * dit ici doit y être vrai ; la transmission par une plateforme agréée n'est pas faite par le plugin.
 */
@Component({
  selector: 'ea-facturation',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon, PageHero, SectionHead, TimeMock, InvoiceMock],
  template: `
    <ea-page-hero
      eyebrow="Temps, facturation, règlements"
      [parent]="{ label: 'Fonctionnalités', path: ROUTES.fonctionnalites }"
    >
      <span heading>Du temps passé à la facture réglée, <em>dans le dossier</em></span>
      <span lede>
        Le temps se saisit dans le dossier, la facture en part, le règlement s’y impute. Factures
        numérotées sans trou, figées une fois émises, au format Factur-X.
      </span>
    </ea-page-hero>

    <!-- Temps passé ----------------------------------------------------------- -->
    <section id="temps" class="section" aria-labelledby="temps-h">
      <div class="wrap">
        <div class="feature">
          <div>
            <p class="eyebrow">01 · Temps passé</p>
            <h2 class="feature__title" id="temps-h">
              Chaque diligence, <em>au dixième d’heure</em>
            </h2>
            <p class="lede">
              « Saisir du temps passé… » depuis le dossier : date, avocat, durée, diligence,
              facturable ou non. Les lignes s’ajoutent à la note Temps passés du dossier.
            </p>
            <ul class="feature__points">
              @for (f of temps; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h3>{{ f.title }}</h3>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-time-mock /></div>
        </div>
      </div>
    </section>

    <!-- Facture ---------------------------------------------------------------- -->
    <section id="factures" class="band section" aria-labelledby="factures-h">
      <div class="wrap">
        <ea-section-head
          headingId="factures-h"
          eyebrow="02 · Factures"
          text="Un dossier par facture, comme pour les actes. Le brouillon reste modifiable ; l’émission lui donne un numéro, un PDF et une empreinte, puis le fige."
        >
          Une facture émise <em>ne se modifie plus</em>
        </ea-section-head>

        <ol class="flow">
          @for (s of cycle; track s.title) {
            <li [class.is-ai]="s.kind === 'key'" [class.is-human]="s.kind === 'ok'">
              <span class="who">{{ s.who }}</span>
              <h3>{{ s.title }}</h3>
              <p>{{ s.text }}</p>
            </li>
          }
        </ol>

        <div class="feature feature--reverse" style="margin-top: clamp(3rem, 6vw, 4.5rem)">
          <div>
            <ul class="feature__points" style="margin-top: 0">
              @for (f of factures; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h3>{{ f.title }}</h3>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-invoice-mock /></div>
        </div>
      </div>
    </section>

    <!-- Facture électronique ------------------------------------------------- -->
    <section id="facture-electronique" class="section" aria-labelledby="fe-h">
      <div class="wrap">
        <ea-section-head
          headingId="fe-h"
          eyebrow="03 · Facture électronique"
          text="La réforme impose aux cabinets de recevoir des factures électroniques depuis septembre 2026, puis d’en émettre à partir de septembre 2027 pour les petites structures. L’application produit les factures au bon format."
        >
          Factur-X, <em>dès l’émission</em>
        </ea-section-head>

        <div class="grid grid--3">
          @for (f of electronique; track f.title) {
            <article class="card">
              <div class="card__icon"><ea-icon [name]="f.icon" [size]="22" /></div>
              <h3>{{ f.title }}</h3>
              <p [innerHTML]="f.text"></p>
            </article>
          }
        </div>

        <div class="callout callout--warn" style="margin-top: 1.75rem">
          <ea-icon name="info" [size]="18" />
          <div>
            <strong>La transmission n’est pas faite par l’application.</strong> Elle produit la
            facture Factur-X et le XML ; leur dépôt auprès d’une plateforme agréée reste à faire par
            le cabinet. Le XML n’a pas encore été validé par une plateforme agréée.
          </div>
        </div>
      </div>
    </section>

    <!-- Règlements ------------------------------------------------------------ -->
    <section id="reglements" class="band section" aria-labelledby="reglements-h">
      <div class="wrap">
        <ea-section-head
          headingId="reglements-h"
          eyebrow="04 · Règlements et suivi"
          text="Chaque encaissement est une note, imputée sur une ou plusieurs factures. Réglé, reste dû et état de paiement se recalculent seuls, sur la facture et sur le dossier."
        >
          Savoir qui doit quoi, <em>sans tableur</em>
        </ea-section-head>

        <div class="grid grid--pairs">
          @for (f of reglements; track f.title) {
            <article class="card">
              <div class="card__icon"><ea-icon [name]="f.icon" [size]="22" /></div>
              <h3>{{ f.title }}</h3>
              <p [innerHTML]="f.text"></p>
            </article>
          }
        </div>
      </div>
    </section>

    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Hors périmètre, assumé</p>
            <h2>L’application facture, <em>le comptable tient les comptes.</em></h2>
            <p class="lede" style="margin-top: 0.75rem">
              Ni comptabilité, ni fonds de tiers : pour la CARPA, seule la référence du règlement
              est notée. Le livre des recettes part chez votre comptable en CSV.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.installation"
              >Installer l’application</a
            >
            <a class="btn btn--onDark btn--lg" [routerLink]="ROUTES.fonctionnalites"
              >Toutes les fonctionnalités</a
            >
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class FacturationPage {
  protected readonly ROUTES = ROUTES;

  protected readonly temps: Point[] = [
    {
      icon: 'sliders',
      title: 'Le mode d’honoraires du dossier',
      text: 'Horaire avec son taux, forfait avec son montant, ou aide juridictionnelle avec le numéro de décision. Fixé sur la fiche du dossier, contrôlé par l’application.',
    },
    {
      icon: 'clock',
      title: 'Le temps non facturé, toujours à jour',
      text: 'Heures facturables pas encore facturées, et leur montant au taux du dossier. Un tableau de bord les liste pour tout le cabinet.',
    },
    {
      icon: 'wand',
      title: 'Facturer le temps non facturé',
      text: 'Une commande prépare le brouillon de facture avec ces lignes. À l’émission, chaque ligne est marquée facturée, avec le lien vers sa facture.',
    },
  ];

  protected readonly cycle = [
    {
      kind: 'draft',
      who: 'Brouillon',
      title: 'Préparer',
      text: 'Un ou plusieurs clients, lignes d’honoraires et débours, TVA ; totaux recalculés. Supprimable sans consommer de numéro.',
    },
    {
      kind: 'key',
      who: 'Émettre',
      title: 'Contrôler et numéroter',
      text: 'Identité et adresse du client, objet, lignes, coordonnées du cabinet, ordre des dates : sinon, pas d’émission.',
    },
    {
      kind: 'key',
      who: 'Émise',
      title: 'Figer',
      text: 'Numéro AAAA-NNNN du registre, Word et PDF Factur-X, empreinte. Toute modification ultérieure est signalée.',
    },
    {
      kind: 'draft',
      who: 'Partielle',
      title: 'Encaisser',
      text: 'Les règlements s’imputent ; le reste dû se recalcule. Échéance dépassée : la facture passe « à relancer ».',
    },
    {
      kind: 'ok',
      who: 'Payée',
      title: 'Solder',
      text: 'Réglée en totalité, ou soldée sans règlement. Une erreur se corrige par un avoir, jamais en retouchant la facture.',
    },
  ];

  protected readonly factures: Point[] = [
    {
      icon: 'hash',
      title: 'Numérotation sans trou',
      text: 'Le numéro vient du registre des factures, une suite par année, écrit avant la note. L’application contrôle qu’il n’y a ni trou, ni doublon, et que les dates se suivent.',
    },
    {
      icon: 'lock',
      title: 'Inaltérabilité',
      text: 'L’empreinte de la facture émise est recalculée à chaque contrôle. Une facture modifiée après émission est signalée « Facture émise modifiée ».',
    },
    {
      icon: 'layers',
      title: 'Votre facture, votre papier à en-tête',
      text: 'Le texte vient du modèle <span class="path">Modèles/Factures/Facture.md</span> (destinataires, honoraires, totaux, mentions), la mise en page d’un modèle Word du cabinet.',
    },
    {
      icon: 'refresh',
      title: 'Avoirs et provisions',
      text: 'Annuler par un avoir, total ou partiel, dans la même suite de numéros. Factures de provision, déduites ensuite de la facture définitive.',
    },
  ];

  protected readonly electronique: Point[] = [
    {
      icon: 'file',
      title: 'PDF/A-3 avec XML intégré',
      text: 'La facture émise est une Factur-X : un PDF lisible par le client, qui embarque le XML CII conforme à la norme EN 16931.',
    },
    {
      icon: 'briefcase',
      title: 'Clients professionnels',
      text: 'SIREN et numéro de TVA sur la fiche du client, repris dans la facture. Pour une facture déjà émise, « Générer la Factur-X (copie) ».',
    },
    {
      icon: 'code',
      title: 'XML seul',
      text: '« Générer la facture électronique (XML) » produit le fichier CII EN 16931, pour une plateforme ou un logiciel tiers.',
    },
  ];

  protected readonly reglements: Point[] = [
    {
      icon: 'database',
      title: 'Enregistrer un règlement',
      text: 'Date, montant, mode (virement, chèque, carte, CARPA, espèces, prélèvement), payeur et référence. Imputé sur une ou plusieurs factures ; un trop-perçu est signalé.',
    },
    {
      icon: 'mail',
      title: 'Relancer le client',
      text: 'Depuis la facture : un courriel au client, facture jointe, que vous relisez avant l’envoi. La date et le nombre de relances sont gardés.',
    },
    {
      icon: 'radar',
      title: 'Tableaux de bord',
      text: 'Factures impayées, à relancer, chiffre d’affaires du mois et de l’année, règlements de l’année par mode, temps non facturé.',
    },
    {
      icon: 'download',
      title: 'Pour le comptable',
      text: 'Export CSV du livre des recettes et du journal des factures, encaissements ventilés HT, TVA et débours.',
    },
  ];
}
