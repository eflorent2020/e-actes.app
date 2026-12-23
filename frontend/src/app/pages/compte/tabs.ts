/** Les onglets de la page du compte et leur adresse (/compte#<id>). Fonctions pures, testées (tabs.spec.ts). */

export type AccountTab = 'facturation' | 'appareils' | 'sauvegardes';

export const ACCOUNT_TABS: readonly { id: AccountTab; label: string; icon: string }[] = [
  { id: 'facturation', label: 'Facturation', icon: 'file' },
  { id: 'appareils', label: 'Appareils', icon: 'laptop' },
  { id: 'sauvegardes', label: 'Sauvegardes', icon: 'cloud' },
];

/** L'onglet d'une adresse : son fragment, sinon Facturation. */
export function tabOf(fragment: string | null | undefined): AccountTab {
  return ACCOUNT_TABS.find((t) => t.id === fragment)?.id ?? 'facturation';
}

/** L'onglet où mène une touche depuis `current` (null : la touche ne change pas d'onglet). */
export function tabAfter(current: AccountTab, key: string): AccountTab | null {
  const i = ACCOUNT_TABS.findIndex((t) => t.id === current);
  const n = ACCOUNT_TABS.length;
  const to: Record<string, number> = {
    ArrowRight: (i + 1) % n,
    ArrowLeft: (i + n - 1) % n,
    Home: 0,
    End: n - 1,
  };
  return key in to ? ACCOUNT_TABS[to[key]].id : null;
}
