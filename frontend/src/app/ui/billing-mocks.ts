import { ChangeDetectionStrategy, Component, computed } from '@angular/core';

import { EaIcon } from './icon';

/**
 * Maquettes de la facturation, d'après le CHANGELOG et le schéma du plugin (notes `temps`, `facture`,
 * `reglement`). Données fictives.
 */

interface TimeLine {
  date: string;
  avocat: string;
  h: number;
  diligence: string;
  facturable: boolean;
  facture: string;
}

@Component({
  selector: 'ea-time-mock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <figure class="console" aria-label="Temps passés d’un dossier (données fictives)">
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">2026-014 Martin c. Dupont/Facturation/Temps passés.md</span>
      </div>
      <div class="vault__note">
        <dl class="props">
          <dt>mode_honoraires</dt>
          <dd>Horaire</dd>
          <dt>taux_horaire</dt>
          <dd>{{ rate }} € HT</dd>
        </dl>
        <div class="table-scroll" tabindex="0" role="region" aria-label="Relevé de temps">
          <table class="bordereau timesheet">
            <thead>
              <tr>
                <th scope="col">Date</th>
                <th scope="col">Durée</th>
                <th scope="col">Diligence</th>
                <th scope="col">Facture</th>
              </tr>
            </thead>
            <tbody>
              @for (l of lines; track l.diligence) {
                <tr [class.is-new]="l.facturable && !l.facture" [class.is-muted]="!l.facturable">
                  <td>{{ l.date }}</td>
                  <td>{{ hours(l.h) }}</td>
                  <td>{{ l.diligence }}</td>
                  <td>{{ l.facturable ? l.facture || '—' : 'non facturable' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        <div class="totals">
          <span>Non facturé</span>
          <b>{{ hours(unbilled()) }} · {{ euros(unbilled() * rate) }} HT</b>
        </div>
      </div>
      <figcaption class="anon__dict">
        <ea-icon name="clock" [size]="14" />
        <span
          >« Facturer le temps non facturé » prépare le brouillon de facture avec ces lignes.</span
        >
      </figcaption>
    </figure>
  `,
})
export class TimeMock {
  protected readonly rate = 200;
  protected readonly lines: TimeLine[] = [
    {
      date: '2026-11-04',
      avocat: 'IRT',
      h: 1.5,
      diligence: 'Rendez-vous client',
      facturable: true,
      facture: '2026-0041',
    },
    {
      date: '2026-11-20',
      avocat: 'IRT',
      h: 2.4,
      diligence: 'Rédaction des conclusions n°2',
      facturable: true,
      facture: '',
    },
    {
      date: '2026-12-02',
      avocat: 'IRT',
      h: 0.3,
      diligence: 'Appel du greffe',
      facturable: false,
      facture: '',
    },
    {
      date: '2026-12-16',
      avocat: 'IRT',
      h: 1,
      diligence: 'Analyse des pièces adverses',
      facturable: true,
      facture: '',
    },
  ];
  protected readonly unbilled = computed(() =>
    this.lines.filter((l) => l.facturable && !l.facture).reduce((s, l) => s + l.h, 0),
  );
  protected hours(h: number): string {
    return `${h.toLocaleString('fr-FR', { maximumFractionDigits: 1 })} h`;
  }
  protected euros(n: number): string {
    return n.toLocaleString('fr-FR', {
      style: 'currency',
      currency: 'EUR',
      maximumFractionDigits: 0,
    });
  }
}

@Component({
  selector: 'ea-invoice-mock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EaIcon],
  template: `
    <figure class="console" aria-label="Une facture émise et ses règlements (données fictives)">
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">Facturation/Factures/2026-0042 Conclusions n°2/_Facture.md</span>
      </div>
      <div class="vault__note">
        <div class="cluster" style="gap: 0.5rem">
          <span class="chip chip--sm chip--brand"
            ><ea-icon name="lock" [size]="11" /> émise · figée</span
          >
          <span class="chip chip--sm chip--accent">partielle</span>
          <span class="chip chip--sm chip--dark">Factur-X</span>
        </div>
        <p class="vault__title">Facture 2026-0042</p>
        <dl class="props">
          <dt>clients</dt>
          <dd>[[Claire MARTIN]]</dd>
          <dt>date_echeance</dt>
          <dd>2027-01-17</dd>
          <dt>empreinte</dt>
          <dd>sha256:9f2c…41ab</dd>
        </dl>
        <div class="invoice">
          <div><span>Honoraires (3,4 h × 200 €)</span><b>680,00 €</b></div>
          <div><span>Débours</span><b>45,00 €</b></div>
          <div><span>TVA 20 %</span><b>136,00 €</b></div>
          <div class="invoice__total"><span>Total TTC</span><b>861,00 €</b></div>
          <div class="invoice__paid">
            <span>Réglé · virement du 2026-12-20</span><b>− 400,00 €</b>
          </div>
          <div class="invoice__due"><span>Reste dû</span><b>461,00 €</b></div>
        </div>
      </div>
      <figcaption class="anon__dict">
        <ea-icon name="mail" [size]="14" />
        <span
          >Échéance passée : « Relancer le client » prépare un courriel avec la facture
          jointe.</span
        >
      </figcaption>
    </figure>
  `,
})
export class InvoiceMock {}
