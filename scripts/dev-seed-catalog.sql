-- Catalogue de démonstration pour la pile LOCALE uniquement (docker compose, prestataire de paiement `fake`) :
-- les trois offres de CONCEPTION-facturation.md §F17, comme en production, pour travailler l'espace client.
-- Idempotent. En production, le catalogue se gère par l'administration (actions ⚿), jamais par ce script.
--
--   docker exec -i alex-db-1 psql -U alex -d alex < scripts/dev-seed-catalog.sql
SET search_path = alex;

INSERT INTO llm_plan (code, display_name, monthly_budget_micro_eur, requests_per_minute, concurrent_streams,
                      max_request_bytes, eu_only)
VALUES ('essai', 'IA Essentiel — essai', 5000000, 20, 2, 1048576, false)
ON CONFLICT (code) DO NOTHING;

INSERT INTO billing_product (code, display_name, description, kind, family, tier, fulfillments, grants_roles, config,
                             eligible_roles, purchasable, active, sort_order)
VALUES
  ('cabinet-byok', 'Cabinet — sans IA (votre propre clé)', 'OCR, MCP et sauvegarde chiffrée (10 Go).',
   'SUBSCRIPTION', 'BASE', 1, '{ROLE,BACKUP_QUOTA}', '{CUSTOMER}', '{"backup_quota_bytes": 10000000000}',
   '{USER}', true, true, 1),
  ('cabinet-ia-essentiel', 'Cabinet — IA Essentiel', 'OCR, MCP, sauvegarde (10 Go) et 20 € de crédits IA par mois.',
   'SUBSCRIPTION', 'BASE', 2, '{ROLE,BACKUP_QUOTA,LLM_ALLOWANCE}', '{CUSTOMER,LLM_ROUTER}',
   '{"backup_quota_bytes": 10000000000, "llm_plan": "essentiel", "trial_llm_plan": "essai"}', '{USER}', true, true, 2),
  ('credits-ia-50', 'Crédits IA — recharge 50 €', '50 € de crédits IA, valables 12 mois.',
   'ONE_OFF', 'LLM_CREDITS', 1, '{LLM_CREDITS}', '{}', '{"credits_micro_eur": 50000000, "validity_days": 365}',
   '{LLM_ROUTER}', true, true, 3)
ON CONFLICT (code) DO NOTHING;

INSERT INTO billing_price (product_id, amount_ht_cents, billing_interval, trial_days, active)
SELECT p.id, v.ht, v.interval, v.trial, true
FROM (VALUES ('cabinet-byok', 1900, 'MONTH', 30), ('cabinet-ia-essentiel', 4900, 'MONTH', 30),
             ('credits-ia-50', 5000, 'NONE', 0)) AS v(code, ht, interval, trial)
JOIN billing_product p ON p.code = v.code
WHERE NOT EXISTS (SELECT 1 FROM billing_price x WHERE x.product_id = p.id AND x.active);

-- Vendeur fictif (sans vendeur, aucune facture ne peut être émise) : aucune identité réelle, SIREN de test.
INSERT INTO billing_seller (valid_from, legal_name, legal_form, address, siren, vat_regime, late_payment_terms,
                            contact_email)
SELECT now() - interval '1 day', 'Vendeur de démonstration (pile locale)', 'SAS', '1 rue de l''Exemple, 75000 Paris',
       '100000009', 'STANDARD',
       'Pénalités de retard : trois fois le taux d''intérêt légal ; indemnité forfaitaire de 40 € pour frais de recouvrement.',
       'demo@example.invalid'
WHERE NOT EXISTS (SELECT 1 FROM billing_seller);
