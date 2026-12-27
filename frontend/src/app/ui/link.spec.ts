import { describe, expect, it } from 'vitest';

import { linkifyBrand } from './link';

describe('linkifyBrand', () => {
  it('échappe le HTML avant tout (rendu innerHTML)', () => {
    expect(linkifyBrand('<script>alert(1)</script>')).toBe('&lt;script&gt;alert(1)&lt;/script&gt;');
  });

  it('alex-app.fr seul devient un lien vers l’accueil', () => {
    expect(linkifyBrand('Le compte alex-app.fr régule l’accès.')).toBe(
      'Le compte <a href="/">alex-app.fr</a> régule l’accès.',
    );
  });

  it('mcp.alex-app.fr devient un lien vers le site MCP', () => {
    expect(linkifyBrand('via mcp.alex-app.fr :')).toBe(
      'via <a href="https://mcp.alex-app.fr/" rel="noopener">mcp.alex-app.fr</a> :',
    );
  });

  it('les hostnames techniques restent du texte', () => {
    expect(linkifyBrand('part vers ocr.alex-app.fr.')).toBe('part vers ocr.alex-app.fr.');
    expect(linkifyBrand('site www.alex-app.fr')).toBe('site www.alex-app.fr');
  });

  it('plusieurs mentions dans le même texte', () => {
    const out = linkifyBrand('alex-app.fr ne vend pas d’IA ; alex-app.fr prépare le contexte.');
    expect(out.match(/<a href="\/">alex-app\.fr<\/a>/g)).toHaveLength(2);
  });

  it('sans mention, le texte est inchangé (hors échappement)', () => {
    expect(linkifyBrand('Rien à lier ici.')).toBe('Rien à lier ici.');
  });

  it('Obsidian devient un lien vers le site officiel français', () => {
    expect(linkifyBrand('L’application s’exécute dans Obsidian, sur votre ordinateur.')).toBe(
      'L’application s’exécute dans <a href="https://obsidian.md/fr/" rel="noopener">Obsidian</a>, sur votre ordinateur.',
    );
  });

  it('marque et Obsidian cohabitent dans le même texte', () => {
    const out = linkifyBrand('alex-app.fr fournit l’interface dans Obsidian.');
    expect(out).toContain('<a href="/">alex-app.fr</a>');
    expect(out).toContain('<a href="https://obsidian.md/fr/" rel="noopener">Obsidian</a>');
  });
});
