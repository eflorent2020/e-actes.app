import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/**
 * Le jeu d'icônes du site : des tracés 24×24 à un seul `<path>`, dessinés au
 * trait. Un seul attribut `d` — rien à sanitizer, un rendu identique au
 * pré-rendu et dans le navigateur.
 */

const circle = (cx: number, cy: number, r: number): string =>
  `M${cx - r},${cy}a${r},${r} 0 1,0 ${r * 2},0a${r},${r} 0 1,0 ${-r * 2},0`;

export const ICONS = {
  check: 'M4.5 12.5l5 5 10-11',
  cross: 'M6.5 6.5l11 11m0-11l-11 11',
  plus: 'M12 5.5v13m-6.5-6.5h13',
  minus: 'M5.5 12h13',
  'arrow-right': 'M4.5 12h14m-5.5-5.5l5.5 5.5-5.5 5.5',
  'arrow-down': 'M12 4.5v14m-5.5-5.5l5.5 5.5 5.5-5.5',
  'arrow-up': 'M12 19.5v-14m-5.5 5.5L12 5.5l5.5 5.5',
  'arrow-up-right': 'M7 17 17 7m-8.5 0H17v8.5',
  'chevron-down': 'M6 9.5l6 6 6-6',
  menu: 'M3.5 7h17m-17 5h17m-17 5h17',
  pause: 'M9 6.5v11m6-11v11',
  /** Une flamme (« brûlant ») : ce qui compte vraiment. */
  fire: 'M12 3.5c.7 3.2-1.9 4.9-3.2 6.8A5.7 5.7 0 0 0 7.5 14a4.5 4.5 0 0 0 4.5 6.5 4.6 4.6 0 0 0 4.5-4.7c0-2.5-1.6-3.8-2.2-5.8-.5 1.3-1.2 2-2.1 2.4.7-2.9.4-5.9-.2-8.9zM12 20.5a2.3 2.3 0 0 1-2.2-2.5c.1-1.3 1-2 1.5-3 .5.8 1.5 1.3 1.9 2.4.4 1.4-.2 3.1-1.2 3.1z',
  /** Le symbole international d'accès : une personne en fauteuil roulant. */
  wheelchair: `${circle(11, 4.6, 1.6)}M11 7.6v5.6h4.6l2.2 4.8M11 10.3h4.2M8.4 10.6a5.3 5.3 0 1 0 6.9 6.9`,
  play: 'M8.5 6.5v11l9-5.5z',
  close: 'M6.5 6.5l11 11m0-11l-11 11',
  book: 'M5 4h9.5a2.5 2.5 0 0 1 2.5 2.5V20H7.5A2.5 2.5 0 0 1 5 17.5zM17 12H8m9 3.5H8',
  'book-open':
    'M12 6.5C10.4 5.1 8 4.6 4 5.2V19c4-.6 6.4-.1 8 1.3 1.6-1.4 4-1.9 8-1.3V5.2c-4-.6-6.4-.1-8 1.3m0 0V20',
  clock: `${circle(12, 12, 8.5)}M12 7v5.3l3.6 2.2`,
  landmark: 'M3.5 20h17M5.5 20v-8.5M10 20v-8.5M14 20v-8.5M18.5 20v-8.5M3.5 11.5h17M12 3.5 4 8h16z',
  scales: `${circle(12, 12, 8.5)}M12 7.5v9M8.5 16.5h7M8 10.5h8M8 10.5 6 14a2.2 2.2 0 0 0 4 0zM16 10.5 14 14a2.2 2.2 0 0 0 4 0z`,
  link: 'M10.5 13.5a4 4 0 0 0 5.7 0l2.3-2.3a4 4 0 0 0-5.7-5.7l-1 1M13.5 10.5a4 4 0 0 0-5.7 0L5.5 12.8a4 4 0 0 0 5.7 5.7l1-1',
  spark:
    'M12 3.2l1.9 4.6 4.6 1.9-4.6 1.9L12 16.2l-1.9-4.6-4.6-1.9 4.6-1.9zM18.5 15.5l.8 2 2 .8-2 .8-.8 2-.8-2-2-.8 2-.8z',
  shield: 'M12 3.5 5.5 6v5.4c0 4.1 2.7 7.3 6.5 8.6 3.8-1.3 6.5-4.5 6.5-8.6V6zM9 12l2.2 2.2L15.5 10',
  refresh: 'M20 12a8 8 0 1 1-2.4-5.7M20 4.5V9h-4.5',
  contract: 'M6.5 3.5h7l4.5 4.5v12h-11.5zM13.5 3.5V8H18M9.5 12.5h5.5m-5.5 3.5h5.5',
  briefcase: 'M4.5 8h15v11h-15zM9 8V5.5h6V8M4.5 13h15',
  graduation:
    'M3.5 9.5 12 5l8.5 4.5L12 14zM6.5 11.5v4.2c0 1.6 2.5 2.8 5.5 2.8s5.5-1.2 5.5-2.8v-4.2M20.5 10v5.5',
  code: 'M9 7.5 4.5 12 9 16.5M15 7.5 19.5 12 15 16.5',
  terminal: 'M4 4.5h16v15H4zM7.5 10l2 2-2 2M12.5 14.5h4',
  pen: 'M4.5 19.5l4-1L18.6 8.9a1.8 1.8 0 0 0 0-2.5l-1-1a1.8 1.8 0 0 0-2.5 0L5 15.5zM14.5 6.5l3 3',
  radar: 'M3.5 12.5h4l2.5-6.5 4 13 2.5-6.5h4',
  search: `${circle(10.8, 10.8, 6.3)}M15.5 15.5l4 4`,
  lock: 'M6.5 11h11v8.5h-11zM9 11V8.2a3 3 0 0 1 6 0V11',
  key: `${circle(8.5, 14, 4)}M11.5 11.5 20 4m-2.5 0H20v2.5M16 8l-2 2`,
  mail: 'M3.5 6h17v12h-17zM3.5 7l8.5 6 8.5-6',
  file: 'M6.5 3.5h7L18 8v12H6.5zM13.5 3.5V8H18',
  database: `${circle(12, 6.5, 0.6)}M4.5 6.5c0 1.4 3.4 2.5 7.5 2.5s7.5-1.1 7.5-2.5-3.4-2.5-7.5-2.5S4.5 5.1 4.5 6.5m0 0v11c0 1.4 3.4 2.5 7.5 2.5s7.5-1.1 7.5-2.5v-11M4.5 12c0 1.4 3.4 2.5 7.5 2.5s7.5-1.1 7.5-2.5`,
  users: `${circle(9.5, 8.5, 3.5)}M3.5 19.5c0-3 2.7-4.8 6-4.8s6 1.8 6 4.8M16 5.5a3.4 3.4 0 0 1 0 6.6M17.5 14.9c1.9.6 3.2 1.9 3.2 4.1`,
  layers: 'M12 3.5 3.5 8.5 12 13.5l8.5-5zM3.5 13.5 12 18.5l8.5-5M3.5 17.5 12 22.5l8.5-5',
  external: 'M14 4.5h5.5V10M19.5 4.5 12 12M18 13.5v6H4.5V6h6',
  quote:
    'M9.5 6.5C6.5 7.8 4.5 10.4 4.5 14c0 2.4 1.5 4 3.5 4 1.8 0 3.1-1.3 3.1-3 0-1.7-1.2-2.9-2.8-2.9-.4 0-.7 0-1 .1.3-2 1.6-3.7 3.5-4.6zM19 6.5c-3 1.3-5 3.9-5 7.5 0 2.4 1.5 4 3.5 4 1.8 0 3.1-1.3 3.1-3 0-1.7-1.2-2.9-2.8-2.9-.4 0-.7 0-1 .1.3-2 1.6-3.7 3.5-4.6z',
  bolt: 'M13.5 3 5.5 13.5H10L9 21l8.5-10.5H13z',
  seal: `${circle(12, 9.5, 5.5)}M8.7 14.5 7.5 21l4.5-2 4.5 2-1.2-6.5`,
  copy: 'M9 9h10.5v10.5H9zM15 9V4.5H4.5V15H9',
  info: `${circle(12, 12, 8.5)}M12 8h.01M11.2 11.5H12V16h1.2`,
  lifebuoy: `${circle(12, 12, 8.5)}${circle(12, 12, 3.5)}M6 6l3.5 3.5M14.5 14.5 18 18M18 6l-3.5 3.5M9.5 14.5 6 18`,
  alert: 'M12 4 3 19.5h18zM12 10v4m0 2.5h.01',
  target: `${circle(12, 12, 8.5)}${circle(12, 12, 4)}M12 3.5v3M12 17.5v3M3.5 12h3M17.5 12h3`,
  sliders: 'M4 8h10M18 8h2M4 16h4M12 16h8M14 5.5v5M8 13.5v5',
  puzzle:
    'M10 4.5h4a1.5 1.5 0 0 1 0 3h2.5V11a1.5 1.5 0 0 1 0 4v4.5H14a1.5 1.5 0 0 0-4 0H5.5V15a1.5 1.5 0 0 0 0-4V7.5H10a1.5 1.5 0 0 0 0-3',
  git: `${circle(7, 6, 2.2)}${circle(7, 18, 2.2)}${circle(17, 9, 2.2)}M7 8.2v7.6M17 11.2c0 3.8-4 3.2-6.5 4.6`,
  api: 'M8.5 5c-2 0-3 1.1-3 3.2 0 1.9-.4 3-2 3.8 1.6.8 2 1.9 2 3.8C5.5 17.9 6.5 19 8.5 19M15.5 5c2 0 3 1.1 3 3.2 0 1.9.4 3 2 3.8-1.6.8-2 1.9-2 3.8 0 2.1-1 3.2-3 3.2',
  globe: `${circle(12, 12, 8.5)}M3.5 12h17M12 3.5c2.2 2.4 3.3 5.2 3.3 8.5S14.2 18.1 12 20.5c-2.2-2.4-3.3-5.2-3.3-8.5S9.8 5.9 12 3.5`,
  calendar: 'M4.5 6.5h15v13h-15zM8 4v4M16 4v4M4.5 11h15',
  bell: 'M12 4a5.5 5.5 0 0 0-5.5 5.5c0 4-1.5 5.5-1.5 5.5h14s-1.5-1.5-1.5-5.5A5.5 5.5 0 0 0 12 4zM10 18.5a2.2 2.2 0 0 0 4 0',
  'arrow-left': 'M19.5 12h-14m5.5-5.5L5.5 12l5.5 5.5',
  eye: 'M12 5.5c5 0 8.5 4.2 9 6.5-.5 2.3-4 6.5-9 6.5s-8.5-4.2-9-6.5c.5-2.3 4-6.5 9-6.5m0 4.2a2.3 2.3 0 1 0 0 4.6 2.3 2.3 0 0 0 0-4.6',
  'eye-off':
    'M3.5 3.5l17 17M10.9 5.7c.4-.1.7-.1 1.1-.1 5 0 8.5 4.2 9 6.5-.3 1.2-1 2.6-2.1 3.8M6.4 7.5C4.5 8.8 3.3 10.7 3 12.5c.5 2.3 4 6.5 9 6.5 1.4 0 2.7-.3 3.8-.9M9.9 10.4a2.3 2.3 0 0 0 3.1 3.2',
  logout: 'M9.5 20H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h3.5M15.5 8l4 4-4 4M19.5 12h-9',
  flag: 'M6 3.5v17M6 4.5h11l-2 4 2 4H6',
  tag: `${circle(8.5, 8.5, 2)}M3.5 11.5 11.5 3.5H20v8.5l-8 8zM16 8h.01`,
  folder: 'M3.5 6.5h6l2 2h9v10h-17z',
  mask: 'M4 7.5c3-1.3 5.7-1.3 8 0 2.3-1.3 5-1.3 8 0v3.5c0 4.2-3.6 7.5-8 7.5s-8-3.3-8-7.5zM7.5 11.2c.8-.6 1.8-.6 2.6 0M13.9 11.2c.8-.6 1.8-.6 2.6 0',
  scan: 'M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8M20 16v2.5a1.5 1.5 0 0 1-1.5 1.5H16M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16M7.5 12h9',
  wand: 'M4.5 19.5 15 9m-1.5-3.5.5-2 .5 2 2 .5-2 .5-.5 2-.5-2-2-.5zM18.5 11l.4 1.1 1.1.4-1.1.4-.4 1.1-.4-1.1-1.1-.4 1.1-.4z',
  inbox: 'M3.5 13.5 6 5.5h12l2.5 8v5h-17zM3.5 13.5H9a3 3 0 0 0 6 0h5.5',
  cpu: 'M7 7h10v10H7zM10 10h4v4h-4zM9.5 3.5V7m5-3.5V7m-5 10v3.5m5-3.5v3.5M3.5 9.5H7m-3.5 5H7m10-5h3.5m-3.5 5h3.5',
  laptop: 'M5.5 6h13v9h-13zM3 18.5h18l-1.5-3.5h-15z',
  hash: 'M9.5 4 8 20M16 4l-1.5 16M4.5 9h15M4 15h15',
  cloud: 'M7.5 18.5a4 4 0 0 1-.6-8 5.5 5.5 0 0 1 10.6-1.2 4.6 4.6 0 0 1-.5 9.2z',
  'cloud-off':
    'M3.5 3.5l17 17M9.5 6.2a5.5 5.5 0 0 1 8 3.1 4.6 4.6 0 0 1 2.3 7.6M16.5 18.5h-9a4 4 0 0 1-.6-8c.1-.6.3-1.2.6-1.7',
  download: 'M12 4v11m-4.5-4.5L12 15l4.5-4.5M5 19.5h14',
} as const;

export type IconName = keyof typeof ICONS;

@Component({
  selector: 'ea-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: inline-flex;
      vertical-align: middle;
      flex: none;
    }
    svg {
      display: block;
      width: 100%;
      height: 100%;
    }
  `,
  template: `
    <svg
      viewBox="0 0 24 24"
      [attr.width]="size()"
      [attr.height]="size()"
      fill="none"
      stroke="currentColor"
      [attr.stroke-width]="stroke()"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      <path [attr.d]="d()" />
    </svg>
  `,
})
export class EaIcon {
  readonly name = input<string>('check');
  readonly size = input<number | string>(20);
  readonly stroke = input<number>(1.55);

  protected readonly d = computed(() => ICONS[this.name() as IconName] ?? ICONS.check);
}
