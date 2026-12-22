import { ChangeDetectionStrategy, Component } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { PageHero, SectionHead } from '../ui/page-hero';
import { LINKS } from '../content/site';

export const routeMeta: RouteMeta = {
  title: 'Installer e-actes.app dans Obsidian · e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Prérequis et installation de l’application e-actes.app : Obsidian pour ordinateur, Claudian, Templater, et en option un compte PISTE et un compte e-actes.app (OCR et MCP).',
    },
  ],
};

@Component({
  selector: 'ea-demarrer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon, PageHero, SectionHead],
  template: `
    <ea-page-hero eyebrow="Démarrer">
      <span heading>Installer e-actes.app, <em>en quatre étapes</em></span>
      <span lede>
        Tout est dans un seul fichier, moteur d’anonymisation compris. Rien d’autre à installer que
        deux plugins Obsidian dont e-actes.app a besoin.
      </span>
    </ea-page-hero>

    <section class="section">
      <div class="wrap">
        <div class="grid grid--sidebar grid--sidebar--reverse">
          <div>
            <ol class="steps">
              <li>
                <div>
                  <h3>Obsidian pour ordinateur</h3>
                  <p>
                    Windows, macOS ou Linux. Créez un coffre pour le cabinet, ou ouvrez celui que
                    vous avez déjà. L’application utilise des fonctions de l’application de bureau :
                    elle ne fonctionne pas sur mobile.
                  </p>
                </div>
              </li>
              <li>
                <div>
                  <h3>Claudian et Templater</h3>
                  <p>
                    Depuis <span class="cmd">Réglages → Modules complémentaires</span>, installez et
                    activez <a [href]="links.claudian" rel="noopener">Claudian</a> (l’assistant IA
                    dans Obsidian, avec votre clé d’API) et Templater.
                  </p>
                </div>
              </li>
              <li>
                <div>
                  <h3>L’application e-actes.app</h3>
                  <p>
                    Téléchargez <span class="path">e-actes-X.Y.Z.zip</span> depuis la dernière
                    version publiée, décompressez-le dans
                    <span class="path">&lt;coffre&gt;/.obsidian/plugins/</span> (il contient un
                    dossier <span class="path">e-actes/</span>), puis activez
                    <span class="cmd">e-actes.app</span> dans les modules complémentaires.
                  </p>
                  <p style="margin-top: 1rem">
                    <a class="btn btn--primary" [href]="links.release" rel="noopener">
                      <ea-icon name="download" [size]="17" /> Télécharger la dernière version
                    </a>
                  </p>
                </div>
              </li>
              <li>
                <div>
                  <h3>Premier lancement</h3>
                  <p>
                    L’application crée les dossiers système, de
                    <span class="path">00 A classer</span> à <span class="path">70 Archives</span>,
                    les tableaux de bord et les fichiers de contexte de l’assistant. Ce qui existe
                    déjà n’est pas modifié.
                  </p>
                </div>
              </li>
            </ol>

            <div class="callout" style="margin-top: 2rem">
              <ea-icon name="info" [size]="18" />
              <div>
                La publication dans le catalogue des modules communautaires d’Obsidian est en cours.
                D’ici là, l’installation se fait depuis la page des versions, comme ci-dessus.
              </div>
            </div>
          </div>

          <aside class="sticky-side stack">
            <article class="card card--accent">
              <h3>En option</h3>
              <ul class="card__list">
                @for (o of options; track o.title) {
                  <li>
                    <ea-icon name="plus" [size]="16" />
                    <span
                      ><strong>{{ o.title }}</strong> : {{ o.text }}</span
                    >
                  </li>
                }
              </ul>
            </article>
            <article class="card">
              <h3>Besoin d’aide ?</h3>
              <p>
                Le guide utilisateur détaillé est en français, dans le dépôt de l’application. Pour
                une question :
                <a [href]="'mailto:' + links.mail.support">{{ links.mail.support }}</a>.
              </p>
              <div class="card__foot">
                <a class="textlink" [href]="links.code" rel="noopener">
                  Le dépôt GitHub <ea-icon name="external" [size]="14" />
                </a>
              </div>
            </article>
          </aside>
        </div>
      </div>
    </section>

    <section class="band section" aria-labelledby="premier-h">
      <div class="wrap">
        <ea-section-head
          headingId="premier-h"
          eyebrow="La première heure"
          text="Un ordre conseillé pour prendre l’application en main sur un dossier réel."
        >
          Par où commencer
        </ea-section-head>
        <ol class="flow">
          @for (s of firstHour; track s.title) {
            <li [class.is-ai]="s.ai">
              <span class="who">{{ s.who }}</span>
              <h4>{{ s.title }}</h4>
              <p>{{ s.text }}</p>
            </li>
          }
        </ol>
      </div>
    </section>
  `,
})
export default class DemarrerPage {
  protected readonly links = LINKS;

  protected readonly options = [
    {
      title: 'Compte PISTE',
      text: 'gratuit, sur piste.gouv.fr, pour la vérification des références et les fiches de jurisprudence de l’application.',
    },
    {
      title: 'Compte e-actes.app',
      text: 'pour l’OCR des pièces scannées (ocr.e-actes.app) et le serveur MCP du droit (mcp.e-actes.app). Il sert uniquement à en réguler l’accès : vos dossiers restent sur votre poste.',
    },
    { title: 'Messagerie', text: 'votre serveur IMAP/SMTP, ou Outlook sous Windows.' },
    { title: 'LibreOffice ou Word', text: 'pour exporter les actes en Word ou PDF.' },
  ];

  protected readonly firstHour = [
    {
      who: 'Dossier',
      title: 'Créer un dossier',
      text: 'Bouton « nouveau dossier » dans l’explorateur, puis une procédure et son RG.',
      ai: false,
    },
    {
      who: 'Pièces',
      title: 'Déposer des pièces',
      text: 'Glissez des scans dans « A classer e-actes » sur le bureau, rangez-les dans le dossier.',
      ai: false,
    },
    {
      who: 'Délais',
      title: 'Poser un délai',
      text: 'L’application calcule l’échéance ; vous la confirmez. Elle rejoint l’agenda.',
      ai: false,
    },
    {
      who: 'Secret',
      title: 'Anonymiser',
      text: 'Clic droit sur le dossier. Relisez la copie dans le bac à sable.',
      ai: false,
    },
    {
      who: 'Assistant IA',
      title: 'Demander une critique',
      text: 'Dans Claudian, sur la copie : critique de conclusions, recherche de jurisprudence.',
      ai: true,
    },
  ];
}
