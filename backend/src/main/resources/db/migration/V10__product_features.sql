-- What each offer includes, in plain words (the ✓ list of the sales page and the account's offer cards): in the
-- catalogue, edited by the admins, no longer in the frontend's code.
ALTER TABLE billing_product
    ADD COLUMN features text[] NOT NULL DEFAULT '{}' CHECK (cardinality(features) <= 8);

UPDATE billing_product SET features = ARRAY[
    'Lecture des pièces scannées (OCR)',
    'Outils juridiques de l’assistant (MCP)',
    'Sauvegarde chiffrée de bout en bout, 10 Go',
    'Assistant IA avec votre propre clé (Anthropic, OpenAI…)']
WHERE code = 'cabinet-byok';

UPDATE billing_product SET features = ARRAY[
    'Tout l’offre sans IA',
    '20 € de crédits IA inclus chaque mois',
    'Modèles Mistral AI hébergés dans l’Union européenne',
    'Sans compte chez un fournisseur d’IA']
WHERE code = 'cabinet-ia-essentiel';
