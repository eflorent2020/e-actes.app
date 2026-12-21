-- The billing profile of an account: what a Factur-X invoice (and a quote) must show as buyer identity.
-- One row per account at most, filled by the lawyer on the site (/compte, rubrique « Informations de facturation »).

CREATE TABLE billing_profile (
    -- No surrogate id: the account is the identity. ON DELETE CASCADE, like the other tables of a user:
    -- deleting the account deletes the billing identity, nothing of it is kept.
    user_id     uuid        PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    -- "Raison sociale": one line, as it must be printed on an invoice.
    company     text        NOT NULL,
    -- "Adresse de facturation": free-form postal address, newlines allowed (a French address block is 3-4 lines).
    address     text        NOT NULL,
    -- Numbers are stored normalized: digits only (and upper-case for the VAT number), no separator. The site
    -- groups them for display. They are never re-formatted by hand in an invoice: they are checked once here.
    siren       text        NOT NULL,
    siret       text,                                   -- optional: an establishment number, when known
    vat_number  text,                                   -- optional: French intra-community VAT number
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT billing_profile_company CHECK (length(btrim(company)) BETWEEN 1 AND 160),
    CONSTRAINT billing_profile_address CHECK (length(btrim(address)) BETWEEN 1 AND 500),
    -- SIREN: 9 digits. The Luhn key cannot be checked in SQL, it is checked by the API (BillingRules) before
    -- any write, and it is what an INSEE lookup verifies.
    CONSTRAINT billing_profile_siren CHECK (siren ~ '^[0-9]{9}$'),
    CONSTRAINT billing_profile_siret CHECK (siret IS NULL OR siret ~ '^[0-9]{14}$'),
    -- A SIRET is its SIREN plus a 5-character NIC: a mismatch is a typing mistake, and it would print an
    -- invoice that fails every control.
    CONSTRAINT billing_profile_siret_of_siren CHECK (siret IS NULL OR left(siret, 9) = siren),
    -- Only the French form is accepted: the cabinet is French, and a foreign number is another conversation.
    CONSTRAINT billing_profile_vat_number CHECK (vat_number IS NULL OR vat_number ~ '^FR[0-9]{2}[0-9A-Z]{9}$'),
    CONSTRAINT billing_profile_updated_at CHECK (updated_at >= created_at)
);
