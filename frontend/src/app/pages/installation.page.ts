import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { PageHero, SectionHead } from '../ui/page-hero';
import { LINKS } from '../content/site';
import { RouterLink } from '@angular/router';
import { pageMeta } from '../content/page-meta';
import { AuthService } from '../auth/auth.service';
import { ROUTES } from '../routes';

/**
 * Installation pas à pas : la référence (INSTALL.md du dépôt du plugin renvoie ici, sans contenu propre).
 */
const TITLE = 'Installer alex-app.fr · alex-app.fr';
const DESCRIPTION =
  'Installer alex-app.fr en une vingtaine de minutes : Obsidian, le coffre de départ à télécharger, où le ranger, la configuration du cabinet et l’assistant IA.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.installation),
};

@Component({
  selector: 'ea-installation',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon, PageHero, SectionHead, RouterLink],
  template: `
    <ea-page-hero eyebrow="Installation">
      <span heading>Installer alex-app.fr, <em>en une vingtaine de minutes</em></span>
      <span lede>
        Un compte alex-app.fr, puis Obsidian et le coffre du cabinet, étape par étape.
      </span>
    </ea-page-hero>

    <section class="section section--tight" aria-labelledby="essentiel-h">
      <div class="wrap">
        <h2 id="essentiel-h" class="section-title">L’essentiel avant de commencer</h2>
        <div class="grid grid--4">
          @for (e of essentials; track e.title) {
            <article class="card">
              <div class="card__icon"><ea-icon [name]="e.icon" [size]="22" /></div>
              <h3>{{ e.title }}</h3>
              <p>{{ e.text }}</p>
            </article>
          }
        </div>
      </div>
    </section>

    <section class="section install-steps">
      <div class="wrap">
        <div class="grid grid--sidebar grid--sidebar--reverse">
          <div>
            <!-- Étape 0, le compte : masquée quand le visiteur est connecté ; les suivantes partent de 1. -->
            <ol class="steps" [class.steps--from-zero]="!auth.account()">
              @if (!auth.account()) {
                <li>
                  <div>
                    <h2>Créer votre compte alex-app.fr</h2>
                    <p>
                      Il donne accès à la lecture des pièces scannées, aux outils juridiques de
                      l’assistant et à la sauvegarde chiffrée, qui relie vos postes. Vos dossiers,
                      eux, restent sur votre ordinateur.
                    </p>
                    <p style="margin-top: 1rem">
                      <a class="btn btn--primary" [routerLink]="ROUTES.inscription">
                        <ea-icon name="arrow-right" [size]="17" /> Créer un compte
                      </a>
                    </p>
                    <p class="field__hint">
                      Déjà un compte ? <a [routerLink]="ROUTES.connexion">Se connecter</a>.
                    </p>
                  </div>
                </li>
              }
              <li>
                <div>
                  <h2>Installer Obsidian</h2>
                  <p>
                    Le logiciel dans lequel fonctionne alex-app.fr, gratuit. Téléchargez-le sur
                    <a [href]="links.obsidianDownload" rel="noopener">obsidian.md</a> et
                    installez-le comme n’importe quel logiciel. Il ne fonctionne pas sur tablette ni
                    téléphone.
                  </p>
                </div>
              </li>
              <li>
                <div>
                  <h2>Télécharger le coffre de départ</h2>
                  <p>
                    Le « coffre » est le dossier du cabinet : vos dossiers, vos pièces, votre
                    agenda. Celui-ci contient déjà alex-app.fr et les deux modules dont il a besoin
                    :
                    <strong>Templater</strong> pour les modèles d’actes, <strong>Copilot</strong>,
                    l’interface de travail avec l’assistant IA.
                  </p>
                  <div class="grid grid--2 vault-choice">
                    <article class="card card--accent">
                      <h3>Coffre standard</h3>
                      <p><strong>Pour qui</strong> : la plupart des cabinets.</p>
                      <ul class="card__list">
                        <li>
                          <ea-icon name="check" [size]="16" /><span
                            >alex-app.fr, Templater, Copilot</span
                          >
                        </li>
                      </ul>
                      <p class="vault-choice__action">
                        <a class="btn btn--primary" [href]="links.starterVault" rel="noopener">
                          <ea-icon name="download" [size]="17" /> alex-coffre.zip
                        </a>
                      </p>
                    </article>
                    <article class="card">
                      <h3>Coffre accessible</h3>
                      <p><strong>Pour qui</strong> : navigation au clavier, lecteur d’écran.</p>
                      <ul class="card__list">
                        <li>
                          <ea-icon name="check" [size]="16" /><span>Tout le coffre standard</span>
                        </li>
                        <li>
                          <ea-icon name="plus" [size]="16" /><span
                            ><a
                              href="https://community.obsidian.md/plugins/accessibility-enhancer"
                              rel="noopener"
                              >Accessibility Enhancer</a
                            >
                            : clavier, rôles et noms des éléments, focus visible, animations
                            réduites dans Obsidian</span
                          >
                        </li>
                      </ul>
                      <p class="vault-choice__action">
                        <a
                          class="btn btn--secondary"
                          [href]="links.starterVaultAccessible"
                          rel="noopener"
                        >
                          <ea-icon name="download" [size]="17" /> alex-coffre-accessible.zip
                        </a>
                      </p>
                    </article>
                  </div>
                  <p class="field__hint">
                    Toutes les versions :
                    <a [href]="links.release" rel="noopener">page des versions sur GitHub</a>.
                  </p>
                </div>
              </li>
              <li>
                <div>
                  <h2>Le ranger au bon endroit</h2>
                  <p>
                    <strong>Pas dans un dossier synchronisé</strong> par OneDrive, Dropbox, iCloud
                    ou Google Drive : deux synchronisations sur le même dossier abîment les
                    fichiers, et la sauvegarde chiffrée d’alex-app.fr s’en charge déjà. Décompressez
                    le fichier à l’un de ces emplacements, puis renommez le dossier à votre
                    convenance (« Cabinet »).
                  </p>
                  <ul class="card__list" style="margin-top: 0.75rem">
                    @for (place of places; track place.os) {
                      <li>
                        <ea-icon name="folder" [size]="16" />
                        <span
                          ><strong>{{ place.os }}</strong> :
                          <span class="path">{{ place.path }}</span>{{ place.note }}</span
                        >
                      </li>
                    }
                  </ul>
                  <div class="callout callout--warn" style="margin-top: 1rem">
                    <ea-icon name="alert" [size]="18" />
                    <div>
                      Sous Windows, les dossiers <strong>Documents</strong> et
                      <strong>Bureau</strong>
                      sont souvent synchronisés par OneDrive sans qu’on le sache (petit nuage dans
                      l’Explorateur de fichiers). Chiffrez aussi le disque (BitLocker, FileVault) :
                      en cas de vol, c’est lui qui protège les données de vos clients.
                    </div>
                  </div>
                </div>
              </li>
              <li>
                <div>
                  <h2>L’ouvrir dans Obsidian</h2>
                  <p>
                    <span class="cmd">Ouvrir un dossier comme coffre</span>, choisissez le dossier,
                    puis <span class="cmd">Faire confiance à l’auteur et activer les plugins</span>.
                    alex-app.fr crée l’arborescence du cabinet (dossiers, agenda, modèles) et ouvre
                    la configuration.
                  </p>
                </div>
              </li>
              <li>
                <div>
                  <h2>Configurer le cabinet</h2>
                  <p>
                    La fenêtre <span class="cmd">Configuration du cabinet</span> vous guide ; chaque
                    étape peut être faite plus tard (Ctrl+P, ou Cmd+P sur Mac →
                    <span class="cmd">Configuration initiale…</span>).
                  </p>
                  <ul class="card__list" style="margin-top: 0.75rem">
                    @for (c of config; track c.title) {
                      <li>
                        <ea-icon name="check" [size]="16" />
                        <span
                          ><strong>{{ c.title }}</strong> : {{ c.text }}</span
                        >
                      </li>
                    }
                  </ul>
                </div>
              </li>
              <li>
                <div>
                  <h2>L’assistant IA, facultatif</h2>
                  <p>
                    L’interface de travail avec l’assistant IA, déjà dans le coffre, l’aide à
                    rédiger et à rechercher (Légifrance, Judilibre). Le modèle qui lui répond peut
                    être fourni par alex-app.fr ou par votre propre fournisseur.
                    <a [routerLink]="ROUTES.ressources + '/apportez-votre-ia'"
                      >Comparer les deux voies</a
                    >.
                  </p>
                  <div
                    class="table-wrap"
                    style="margin-top: 1rem"
                    tabindex="0"
                    role="region"
                    aria-label="Les deux voies de l’assistant IA"
                  >
                    <table class="compare compare--fit">
                      <caption class="visually-hidden">
                        Les deux façons de faire répondre l’assistant IA
                      </caption>
                      <thead>
                        <tr>
                          <th scope="col">Voie</th>
                          <th scope="col">Compte à ouvrir</th>
                          <th scope="col">Modèles</th>
                        </tr>
                      </thead>
                      <tbody>
                        @for (a of aiWays; track a.way) {
                          <tr>
                            <th scope="row">{{ a.way }}</th>
                            <td>{{ a.account }}</td>
                            <td>{{ a.models }}</td>
                          </tr>
                        }
                      </tbody>
                    </table>
                  </div>
                  <p style="margin-top: 1rem">
                    <strong>Avec l’offre avec IA d’alex-app.fr</strong> : modèles de Mistral AI
                    exécutés en Europe, sans compte à ouvrir chez un fournisseur. Créez une clé dans
                    votre compte (rubrique « Assistant IA ») et suivez la configuration de Copilot
                    indiquée sur cette page.
                  </p>
                  <p style="margin-top: 1rem">
                    <strong>Avec votre propre fournisseur</strong> : nous recommandons Mistral 5
                    Flash, hébergé dans l’Union européenne, avec la conservation nulle des échanges
                    activée. Créez une clé d’accès pour le cabinet sur la
                    <a [href]="links.mistralConsole" rel="noopener">console de Mistral AI</a>, puis,
                    à l’étape « Assistant IA » de la configuration, suivez la liste de vérification
                    : clé collée dans les réglages de l’assistant, modèle Mistral 5 Flash, connexion
                    aux outils juridiques. À la première ouverture, l’assistant propose d’installer
                    un complément : acceptez. Tout autre fournisseur compatible (un hébergeur
                    européen, par exemple) se règle de la même façon, avec son adresse et sa clé.
                  </p>
                  <p style="margin-top: 1rem">
                    Dans tous les cas, l’assistant s’ouvre par l’icône du robot.
                  </p>
                  <div class="callout" style="margin-top: 1rem">
                    <ea-icon name="lock" [size]="18" />
                    <div>
                      <strong>Secret professionnel</strong> : par défaut, l’assistant ne voit que le
                      bac à sable (copies anonymisées des dossiers), la documentation et, si vous
                      l’autorisez, les notes des dossiers. Jamais les dossiers clients eux-mêmes.
                    </div>
                  </div>
                </div>
              </li>
            </ol>
          </div>

          <aside class="sticky-side stack">
            <article class="card card--accent">
              <h3>Ajouter un poste</h3>
              <p>
                Mêmes étapes 1 à 5, avec le même compte ; à la configuration, choisissez
                <strong>Restaurer</strong>, puis <strong>Rejoindre la sauvegarde</strong> :
              </p>
              <ul class="card__list">
                <li>
                  <ea-icon name="laptop" [size]="16" />
                  <span
                    ><strong>par appairage</strong> : sur un poste déjà relié, Réglages →
                    alex-app.fr → Sauvegarde chiffrée → Appairer un nouveau poste ;</span
                  >
                </li>
                <li>
                  <ea-icon name="key" [size]="16" />
                  <span
                    ><strong>par la phrase de récupération</strong> (12 mots) si aucun autre poste
                    n’est disponible.</span
                  >
                </li>
              </ul>
              <p class="field__hint">
                Dossiers, fiches, modèles et réglages du cabinet reviennent.
              </p>
            </article>
            <article class="card">
              <h3>Mises à jour</h3>
              <p>
                Les compléments du coffre (Templater, Copilot) : Réglages → Plugins communautaires →
                Vérifier les mises à jour. alex-app.fr n’est pas encore dans le catalogue d’Obsidian
                : téléchargez
                <span class="path">alex-plugin-X.Y.Z.zip</span> sur la
                <a [href]="links.release" rel="noopener">dernière version</a>, fermez Obsidian, et
                remplacez le dossier <span class="path">.obsidian/plugins/alex</span> du coffre. Vos
                dossiers et réglages ne sont pas touchés.
              </p>
            </article>
            <article class="card">
              <h3>En cas de problème</h3>
              <ul class="card__list">
                @for (t of trouble; track t.title) {
                  <li>
                    <ea-icon name="info" [size]="16" />
                    <span
                      ><strong>{{ t.title }}</strong> : {{ t.text }}</span
                    >
                  </li>
                }
              </ul>
              <p>
                Une question :
                <a [href]="'mailto:' + links.mail.contact">{{ links.mail.contact }}</a>.
              </p>
              <div class="card__foot">
                <a class="textlink" [href]="links.code" rel="noopener">
                  Le dépôt GitHub et le guide d’utilisation <ea-icon name="external" [size]="14" />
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
              <h3>{{ s.title }}</h3>
              <p>{{ s.text }}</p>
            </li>
          }
        </ol>
      </div>
    </section>
  `,
})
export default class InstallationPage {
  protected readonly auth = inject(AuthService);
  protected readonly links = LINKS;
  protected readonly ROUTES = ROUTES;

  /** L'essentiel avant de commencer (legal design : les réponses aux questions qu'on se pose d'abord). */
  protected readonly essentials = [
    {
      icon: 'clock',
      title: 'Une vingtaine de minutes',
      text: 'Aucune connaissance technique n’est nécessaire.',
    },
    {
      icon: 'laptop',
      title: 'Un ordinateur',
      text: 'Windows, macOS ou Linux. Obsidian ne fonctionne pas sur tablette ni téléphone.',
    },
    {
      icon: 'tag',
      title: 'Obsidian est gratuit',
      text: 'L’abonnement alex-app.fr ouvre les services en ligne, avec 30 jours d’essai.',
    },
    {
      icon: 'lock',
      title: 'Vos dossiers restent chez vous',
      text: 'Sur votre ordinateur, en fichiers ouverts ; la sauvegarde est chiffrée avant envoi.',
    },
  ];

  /** Les deux voies de l'assistant IA, comparées (détail dans le texte de l'étape). */
  protected readonly aiWays = [
    {
      way: 'Offre avec IA alex-app.fr',
      account: 'Aucun : votre compte alex-app.fr suffit',
      models: 'Mistral AI, hébergés dans l’Union européenne',
    },
    {
      way: 'Votre propre fournisseur',
      account: 'Chez le fournisseur (Mistral AI recommandé)',
      models: 'Ceux du fournisseur : Mistral 5 Flash conseillé',
    },
  ];

  protected readonly places = [
    { os: 'Windows', path: 'C:\\Alex\\Cabinet', note: '' },
    {
      os: 'macOS',
      path: '~/Alex/Cabinet',
      note: ' (pas dans « Documents » si iCloud Drive est activé)',
    },
    { os: 'Linux', path: '~/Alex/Cabinet', note: '' },
  ];

  protected readonly config = [
    {
      title: 'Coffre neuf ou restauration',
      text: 'd’une sauvegarde existante (nouveau poste, ordinateur remplacé).',
    },
    {
      title: 'Compte alex-app.fr',
      text: '« Se connecter » ouvre votre navigateur : connectez ce poste au compte créé à l’étape 1.',
    },
    { title: 'Avocat par défaut', text: 'votre fiche (prénom, nom).' },
    {
      title: 'Identité du cabinet',
      text: 'votre SIREN ou SIRET, puis « Rechercher » : raison sociale, adresse et n° de TVA viennent de l’annuaire public des entreprises. Elle s’imprime sur les factures, l’en-tête des documents Word et la signature des courriels.',
    },
    {
      title: 'Messagerie',
      text: 'Outlook sur ce poste (Windows), ou votre messagerie habituelle (Gmail, Microsoft 365, OVH, Gandi, IONOS, Orange, Free…). Gmail demande un « mot de passe d’application ».',
    },
  ];

  protected readonly trouble = [
    {
      title: 'Les plugins ne démarrent pas',
      text: 'Réglages → Plugins communautaires → désactivez le mode restreint, puis activez alex-app.fr, Templater et Copilot.',
    },
    {
      title: 'La sauvegarde refuse de s’activer',
      text: 'le coffre est dans OneDrive, Dropbox ou iCloud : déplacez-le (étape 4), puis rouvrez-le.',
    },
    {
      title: 'L’assistant ne répond pas',
      text: 'Réglages → alex-app.fr → Assistant : la liste de vérification indique ce qui manque (clé du modèle, connexion aux outils juridiques), avec un bouton pour chaque chose à faire.',
    },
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
      text: 'Glissez des scans dans « A classer Alex » sur le bureau, rangez-les dans le dossier.',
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
      text: 'Dans le volet de l’assistant, sur la copie : critique de conclusions, recherche de jurisprudence.',
      ai: true,
    },
  ];
}
