/**
 * Saisie et affichage du second facteur des administrateurs (CONCEPTION-admin-otp.md, SPEC-00-socle.md §4.2).
 * Fonctions pures, testées (otp-code.spec.ts).
 */

const TOTP_RE = /^\d{6}$/;
const RECOVERY_RE = /^([A-Z2-9]{5})-?([A-Z2-9]{5})$/;

/** Le code de l'application, tel que tapé ou collé (« 123 456 ») : 6 chiffres, sinon null. */
export function totpDigits(raw: string): string | null {
  const compact = raw.replace(/\s+/g, '');
  return TOTP_RE.test(compact) ? compact : null;
}

/** Un code de secours (« abcde fghjk », « ABCDE-FGHJK ») mis au format du serveur, sinon null. */
export function recoveryCode(raw: string): string | null {
  const match = raw.replace(/\s+/g, '').toUpperCase().match(RECOVERY_RE);
  return match ? `${match[1]}-${match[2]}` : null;
}

/**
 * Le tracé SVG d'un QR code : un carré d'une unité par module noir, en un seul chemin (pas d'innerHTML, donc
 * rien à faire passer par le sanitizer d'Angular).
 */
export function qrPath(modules: boolean[][]): string {
  const parts: string[] = [];
  modules.forEach((row, y) =>
    row.forEach((dark, x) => {
      if (dark) parts.push(`M${x} ${y}h1v1h-1z`);
    }),
  );
  return parts.join('');
}

/** « 18:52 » : l'heure de Paris à laquelle la saisie se débloque, `seconds` après `now`. */
export function unlockTime(seconds: number, now: Date = new Date()): string {
  return new Date(now.getTime() + seconds * 1000).toLocaleTimeString('fr-FR', {
    hour: '2-digit',
    minute: '2-digit',
    timeZone: 'Europe/Paris',
  });
}

/** Le texte du fichier de codes de secours à télécharger. */
export function recoveryCodesFile(codes: readonly string[], account: string, at: Date): string {
  const day = at.toLocaleDateString('fr-FR', { timeZone: 'Europe/Paris' });
  return [
    `alex-app.fr — codes de secours de ${account} (générés le ${day})`,
    'Chaque code ne sert qu’une fois. Conservez ce fichier hors de l’ordinateur (coffre de mots de passe, papier).',
    '',
    ...codes,
    '',
  ].join('\n');
}
