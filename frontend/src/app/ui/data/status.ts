/** Le rendu d'un statut : libellé français, ton (couleur) et icône — jamais la couleur seule (§8). */
export interface StatusLook {
  label: string;
  tone: 'ok' | 'warn' | 'danger' | 'info' | 'neutral';
  icon: string;
}

/**
 * Les statuts du contrat (openapi.yaml : abonnements, commandes, factures électroniques, confirmations,
 * appareils…). Un statut inconnu s'affiche tel quel, en neutre (statusLook).
 */
export const STATUS_LOOKS: Record<string, StatusLook> = {
  // Abonnements
  TRIALING: { label: 'Essai', tone: 'info', icon: 'clock' },
  ACTIVE: { label: 'Actif', tone: 'ok', icon: 'check' },
  PAST_DUE: { label: 'Paiement en retard', tone: 'danger', icon: 'alert' },
  CANCELED: { label: 'Résilié', tone: 'neutral', icon: 'close' },
  // Commandes
  CREATED: { label: 'Créée', tone: 'neutral', icon: 'file' },
  PENDING_PAYMENT: { label: 'Paiement en attente', tone: 'warn', icon: 'clock' },
  PAID: { label: 'Payée', tone: 'ok', icon: 'check' },
  FAILED: { label: 'Échec', tone: 'danger', icon: 'alert' },
  PARTIALLY_REFUNDED: { label: 'Remboursée en partie', tone: 'warn', icon: 'refresh' },
  REFUNDED: { label: 'Remboursée', tone: 'neutral', icon: 'refresh' },
  DISPUTED: { label: 'Contestée', tone: 'danger', icon: 'flag' },
  // Facture électronique
  NOT_REQUIRED: { label: 'Non requise', tone: 'neutral', icon: 'minus' },
  SENT: { label: 'Transmise', tone: 'info', icon: 'arrow-up-right' },
  ACCEPTED: { label: 'Acceptée', tone: 'ok', icon: 'check' },
  REJECTED: { label: 'Rejetée', tone: 'danger', icon: 'alert' },
  // Confirmations, demandes
  PENDING: { label: 'En attente', tone: 'warn', icon: 'clock' },
  CONFIRMED: { label: 'Confirmée', tone: 'ok', icon: 'check' },
  CANCELLED: { label: 'Annulée', tone: 'neutral', icon: 'close' },
  EXPIRED: { label: 'Expirée', tone: 'neutral', icon: 'clock' },
  APPROVED: { label: 'Approuvée', tone: 'ok', icon: 'check' },
  REFUSED: { label: 'Refusée', tone: 'danger', icon: 'close' },
  CODE_SENT: { label: 'Code envoyé', tone: 'info', icon: 'mail' },
  // Événements du prestataire
  PROCESSED: { label: 'Traité', tone: 'ok', icon: 'check' },
  IGNORED: { label: 'Ignoré', tone: 'neutral', icon: 'minus' },
  // Sauvegarde
  QUARANTINE: { label: 'Quarantaine', tone: 'warn', icon: 'shield' },
  // Exploitation
  DISABLED: { label: 'Désactivé', tone: 'neutral', icon: 'minus' },
  DOWN: { label: 'Hors service', tone: 'danger', icon: 'alert' },
};

export function statusLook(status: string): StatusLook {
  return STATUS_LOOKS[status] ?? { label: status, tone: 'neutral', icon: 'info' };
}
