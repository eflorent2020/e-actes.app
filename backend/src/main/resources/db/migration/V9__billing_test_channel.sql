-- Test and live side by side (MODOP-Stripe.md): the test channel is a provider of its own (STRIPE_TEST, FAKE_TEST),
-- so customers, events, orders and subscriptions are kept apart by their provider code; invoices of the test
-- channel have their own series (TF, TAV) and may be deleted; each price holds a reference per channel.

ALTER TABLE payment_customer DROP CONSTRAINT payment_customer_provider_check;
ALTER TABLE payment_customer ADD CONSTRAINT payment_customer_provider_check
    CHECK (provider IN ('STRIPE', 'FAKE', 'STRIPE_TEST', 'FAKE_TEST'));
ALTER TABLE billing_order DROP CONSTRAINT billing_order_provider_check;
ALTER TABLE billing_order ADD CONSTRAINT billing_order_provider_check
    CHECK (provider IN ('STRIPE', 'FAKE', 'STRIPE_TEST', 'FAKE_TEST'));
ALTER TABLE billing_subscription DROP CONSTRAINT billing_subscription_provider_check;
ALTER TABLE billing_subscription ADD CONSTRAINT billing_subscription_provider_check
    CHECK (provider IN ('STRIPE', 'FAKE', 'STRIPE_TEST', 'FAKE_TEST'));

-- The channel, readable in every query (dashboards, purge): derived from the provider code.
ALTER TABLE billing_order ADD COLUMN livemode boolean GENERATED ALWAYS AS (right(provider, 5) <> '_TEST') STORED;
ALTER TABLE billing_subscription ADD COLUMN livemode boolean GENERATED ALWAYS AS (right(provider, 5) <> '_TEST') STORED;

-- One trial per SIREN and family, per channel: a test trial does not use up the real one.
ALTER TABLE trial_usage ADD COLUMN livemode boolean NOT NULL DEFAULT true;
DROP INDEX trial_usage_one;
CREATE UNIQUE INDEX trial_usage_one ON trial_usage (siren, family, livemode) WHERE reset_at IS NULL;

-- A Stripe price per channel (the live one stays in external_price_ref).
ALTER TABLE billing_price ADD COLUMN external_price_ref_test text;

-- Invoices: the legal series F / AV for live, TF / TAV (numbered TEST-F2027-000001) for test.
ALTER TABLE invoice ADD COLUMN livemode boolean NOT NULL DEFAULT true;
ALTER TABLE invoice_sequence DROP CONSTRAINT invoice_sequence_series_check;
ALTER TABLE invoice_sequence ADD CONSTRAINT invoice_sequence_series_check CHECK (series IN ('F', 'AV', 'TF', 'TAV'));

-- Immutable as before, except that a test invoice may be deleted (the purge of the test data).
CREATE OR REPLACE FUNCTION invoice_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF NOT OLD.livemode THEN
            RETURN OLD;
        END IF;
        RAISE EXCEPTION 'an invoice is never deleted';
    END IF;
    IF (NEW.number, NEW.kind, NEW.order_id, NEW.subscription_id, NEW.corrects_invoice_id, NEW.seller_id,
        NEW.buyer_snapshot, NEW.lines, NEW.total_ht_cents, NEW.total_vat_cents, NEW.total_ttc_cents, NEW.vat_mention,
        NEW.issued_at, NEW.paid_at, NEW.period_start, NEW.period_end, NEW.pdf, NEW.pdf_sha256, NEW.livemode)
       IS DISTINCT FROM
       (OLD.number, OLD.kind, OLD.order_id, OLD.subscription_id, OLD.corrects_invoice_id, OLD.seller_id,
        OLD.buyer_snapshot, OLD.lines, OLD.total_ht_cents, OLD.total_vat_cents, OLD.total_ttc_cents, OLD.vat_mention,
        OLD.issued_at, OLD.paid_at, OLD.period_start, OLD.period_end, OLD.pdf, OLD.pdf_sha256, OLD.livemode) THEN
        RAISE EXCEPTION 'an invoice is immutable';
    END IF;
    RETURN NEW;
END $$;

-- The billing testers pay on the test channel (admins too).
ALTER TABLE app_user DROP CONSTRAINT app_user_roles_known;
ALTER TABLE app_user ADD CONSTRAINT app_user_roles_known
    CHECK (roles <@ ARRAY['USER', 'ADMIN', 'CUSTOMER', 'FREEBIE', 'BACKUP_BETA', 'LLM_ROUTER', 'BILLING_TESTER']::text[]);
