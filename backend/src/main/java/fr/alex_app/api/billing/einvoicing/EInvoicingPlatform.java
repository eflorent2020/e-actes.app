package fr.alex_app.api.billing.einvoicing;

import java.util.UUID;

/**
 * An approved e-invoicing platform (CONCEPTION-facturation.md §F11): the invoices' transmission and the payment
 * data (services). Port only in lot 5: the configuration is stored and checked; the transmission comes with lot 9,
 * before 1 September 2027. Until then every invoice is NOT_REQUIRED.
 */
public interface EInvoicingPlatform {

    /** Sends an issued invoice; returns the platform's reference. */
    String submit(UUID invoiceId, byte[] facturX);

    /** The platform's status of a sent invoice (SENT, ACCEPTED, REJECTED). */
    String status(String reference);
}
