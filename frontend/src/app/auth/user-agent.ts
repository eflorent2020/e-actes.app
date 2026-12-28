/**
 * « Firefox · Windows » à partir de l'en-tête User-Agent d'une session (liste des sessions, SPEC-10 §9). Une
 * indication, pas une identification : l'ordre des tests compte (Edge et Opera se disent aussi Chrome, Chrome se dit
 * aussi Safari). Fonction pure, testée.
 */
const BROWSERS: [RegExp, string][] = [
  [/Edg\//, 'Edge'],
  [/OPR\/|Opera/, 'Opera'],
  [/Firefox\//, 'Firefox'],
  [/Obsidian\//, 'Obsidian'],
  [/Chrome\/|CriOS\//, 'Chrome'],
  [/Safari\//, 'Safari'],
];

const SYSTEMS: [RegExp, string][] = [
  [/iPhone|iPad|iOS/, 'iOS'],
  [/Android/, 'Android'],
  [/Windows/, 'Windows'],
  [/Mac OS X|Macintosh/, 'macOS'],
  [/CrOS/, 'ChromeOS'],
  [/Linux/, 'Linux'],
];

export function browserLabel(userAgent: string | null | undefined): string {
  if (!userAgent) return 'Navigateur inconnu';
  const browser = BROWSERS.find(([re]) => re.test(userAgent))?.[1];
  const system = SYSTEMS.find(([re]) => re.test(userAgent))?.[1];
  if (!browser && !system) return 'Navigateur inconnu';
  return [browser ?? 'Navigateur', system].filter(Boolean).join(' · ');
}
