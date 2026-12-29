-- The billing profile's address in the fields Stripe and Factur-X take (no more splitting a typed block). The
-- profiles typed before are dropped (no customer yet): each account fills it again.
DELETE FROM billing_profile;

ALTER TABLE billing_profile
    DROP COLUMN address,
    ADD COLUMN address_line1 text NOT NULL CHECK (length(btrim(address_line1)) BETWEEN 1 AND 200),
    ADD COLUMN address_line2 text CHECK (address_line2 IS NULL OR length(address_line2) <= 200),
    ADD COLUMN postal_code text NOT NULL CHECK (country <> 'FR' OR postal_code ~ '^[0-9]{5}$'),
    ADD COLUMN city text NOT NULL CHECK (length(btrim(city)) BETWEEN 1 AND 100),
    ADD COLUMN country text NOT NULL DEFAULT 'FR' CHECK (country ~ '^[A-Z]{2}$');
