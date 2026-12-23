import type { AccountBackup, BackupConfirmation } from './api';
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
