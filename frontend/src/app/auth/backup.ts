import type {
  AccountBackup,
  BackupConfirmation,
  BackupDeviceView,
  BackupEventLine,
  BackupUsagePoint,
  BackupVaultView,
  Device,
} from './api';
import { textStamp } from './validators';

/**
 * Les textes du bloc « Sauvegarde » de la page du compte (BACKUP-SPEC.md §7.6) : ce que chaque décision va
 * faire, dit avant qu'on clique. Fonctions pures, testées.
 */
export function requestText(c: BackupConfirmation): {
  title: string;
  detail: string;
  action: string;
} {
  if (c.kind === 'DELETE') {
    return {
      title: 'Suppression de la sauvegarde demandée depuis un poste',
      detail:
        'Toute la sauvegarde chiffrée sera effacée du serveur. Les fichiers restent sur vos postes ; les autres postes cesseront de se synchroniser.',
      action: 'Supprimer la sauvegarde',
    };
  }
  return {
    title: 'Remplacement de la sauvegarde demandé depuis un poste',
    detail:
      'La sauvegarde actuelle sera effacée et remplacée par le coffre de ce poste. Les autres postes devront la rejoindre à nouveau.',
    action: 'Remplacer la sauvegarde',
  };
}

export function quarantineText(q: NonNullable<AccountBackup['quarantine']>): {
  title: string;
  detail: string;
} {
  const since = q.since ? ` le ${textStamp(q.since)}` : '';
  const files = `${q.files} fichier${q.files > 1 ? 's' : ''}`;
  if (q.decision === 'RESTORE') {
    return {
      title: 'Rétablissement en cours',
      detail: `L’état d’avant la suppression de ${files} sera rétabli par le prochain poste connecté (lui seul détient la clé). Ouvrez Obsidian sur l’un de vos postes.`,
    };
  }
  return {
    title: 'Suppression massive mise de côté',
    detail: `Un poste a supprimé ou remplacé ${files}${since}. Par précaution, rien n’a été effacé : confirmez si c’était voulu, sinon rétablissez l’état d’avant.`,
  };
}

/** Les appareils encore reliés, le plus récemment utilisé d'abord. */
export function liveDevices(list: Device[]): Device[] {
  return list
    .filter((d) => !d.revokedAt)
    .sort((a, b) => (b.lastUsedAt ?? b.createdAt).localeCompare(a.lastUsedAt ?? a.createdAt));
}

/** Une ligne de description : ce que l'appareil fait, et sa dernière activité. */
export function deviceLine(d: Device): string {
  const uses = [
    d.resources.includes('https://api.alex-app.fr/backup') ? 'sauvegarde chiffrée' : null,
    d.resources.some((r) => r.includes('ocr')) ? 'OCR' : null,
    d.resources.some((r) => r.includes('mcp')) ? 'outils juridiques (MCP)' : null,
    d.resources.includes('https://api.alex-app.fr/llm') ? 'assistant IA' : null,
  ]
    .filter(Boolean)
    .join(', ');
  const seen = d.lastUsedAt
    ? `utilisé le ${textStamp(d.lastUsedAt)}`
    : `relié le ${textStamp(d.createdAt)}`;
  const until = d.expiresAt ? `, autorisé jusqu’au ${textStamp(d.expiresAt)}` : '';
  return uses ? `${uses} — ${seen}${until}` : `${seen}${until}`;
}

/** Taille lisible, en unités binaires comme le quota (Gio, Mio, Kio). */
export function bytes(n: number): string {
  const units = ['o', 'Kio', 'Mio', 'Gio', 'Tio'];
  let v = n;
  let i = 0;
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024;
    i++;
  }
  return `${i === 0 ? v : v.toFixed(v < 10 ? 1 : 0).replace('.', ',')} ${units[i]}`;
}

/** Part du quota utilisée, en pour cent entier (0 sans quota). */
export const percent = (used: number, quota: number): number =>
  quota > 0 ? Math.min(100, Math.floor((used * 100) / quota)) : 0;

/** État d'un appareil, en clair. */
export function deviceState(d: BackupDeviceView): { text: string; alert: boolean } {
  const disk =
    d.diskEncryption === 'OFF'
      ? ' — disque NON chiffré'
      : d.diskEncryption === 'UNKNOWN'
        ? ' — chiffrement du disque inconnu'
        : '';
  const sync =
    d.state === 'never'
      ? 'pas encore synchronisé'
      : d.state === 'resync'
        ? 'à resynchroniser (plus de 180 jours sans réception)'
        : d.state === 'late'
          ? 'en retard (plus de 30 jours sans réception)'
          : `reçu le ${textStamp(d.lastPullAt as string)}`;
  return { text: sync + disk, alert: d.state !== 'ok' || d.diskEncryption === 'OFF' };
}

const EVENTS: Record<string, string> = {
  VAULT_CREATED: 'Sauvegarde créée',
  VAULT_REPLACED: 'Sauvegarde remplacée',
  VAULT_DELETED: 'Sauvegarde supprimée',
  MASS_DELETE: 'Suppression massive confirmée',
  QUARANTINE: 'Suppression massive mise de côté',
  DEVICE_REVOKED: 'Appareil retiré',
  ROTATION: 'Clés renouvelées',
  WIPE_DONE: 'Coffre effacé sur l’appareil retiré',
  ROLLBACK_DETECTED: 'Retour en arrière de la sauvegarde détecté',
  QUOTA_REACHED: 'Volume plein',
};

/** Une ligne du journal : quoi, quand, quel appareil, combien de fichiers. */
export function eventText(e: BackupEventLine): string {
  const files = e.detail ? /"files":\s*(\d+)/.exec(e.detail)?.[1] : undefined;
  const parts = [
    EVENTS[e.kind] ?? e.kind,
    files ? `${files} fichier${files === '1' ? '' : 's'}` : null,
    e.device,
  ];
  return `${textStamp(e.at)} — ${parts.filter(Boolean).join(', ')}`;
}

/** Tracé de la courbe de l'espace utilisé (SVG, `width` × `height`) ; vide sans au moins deux points. */
export function usagePath(points: BackupUsagePoint[], width: number, height: number): string {
  if (points.length < 2) return '';
  const max = Math.max(...points.map((p) => p.storedBytes), 1);
  const step = width / (points.length - 1);
  return points
    .map(
      (p, i) =>
        `${i ? 'L' : 'M'}${(i * step).toFixed(1)},${(height - (p.storedBytes / max) * height).toFixed(1)}`,
    )
    .join(' ');
}

/** Volumes envoyés et téléchargés du mois en cours. */
export function monthVolumes(
  points: BackupUsagePoint[],
  today: string,
): { up: number; down: number } {
  const month = today.slice(0, 7);
  return points
    .filter((p) => p.day.startsWith(month))
    .reduce((acc, p) => ({ up: acc.up + p.uploadedBytes, down: acc.down + p.downloadedBytes }), {
      up: 0,
      down: 0,
    });
}

/**
 * Fraîcheur de la sauvegarde : la dernière synchronisation (envoi ou réception d'un poste, dernier envoi accepté) si
 * un poste a déjà synchronisé, sinon la date du dernier fichier ; null si rien.
 */
export function lastActivity(
  vault: BackupVaultView,
  devices: BackupDeviceView[],
): { label: string; at: string } | null {
  const syncs = [
    vault.lastCommitAt,
    ...devices.flatMap((d) => [d.lastPushAt, d.lastPullAt]),
  ].filter((t): t is string => !!t);
  if (syncs.length) {
    const at = syncs.reduce((a, b) => (Date.parse(b) > Date.parse(a) ? b : a));
    return { label: 'Dernière synchronisation', at };
  }
  return vault.lastFileAt ? { label: 'Dernier fichier', at: vault.lastFileAt } : null;
}
