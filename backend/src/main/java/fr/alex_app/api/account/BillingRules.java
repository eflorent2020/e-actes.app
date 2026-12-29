package fr.alex_app.api.account;

import java.util.Locale;
import java.util.regex.Pattern;

import fr.alex_app.api.common.ApiException;

/**
 * What a typed billing identity means: separators removed, then the rules INSEE applies (9 digits, the Luhn key,
 * the SIREN as the head of the SIRET) and the French VAT form. Every rejection names the field and says why, so
 * the site prints the reason under the box that caused it.
 *
 * <p>The database repeats the shapes it can express (V3__billing_profile.sql); this class is what turns honest
 * typing ("448 746 757") into the digits an invoice must print, and refuses what a control would refuse later.
 */
final class BillingRules {

    /** What separates the groups a lawyer reads: 448 746 757, 448.746.757, FR 12 345 678 901. */
    private static final Pattern SEPARATORS = Pattern.compile("[\\s.,-/]+");
    private static final Pattern VAT_NUMBER = Pattern.compile("^FR[0-9]{2}[0-9A-Z]{9}$");

    private BillingRules() {
    }

    /** Raison sociale: the one printed line of an invoice header, so a typed line break becomes a space. */
    static String company(String raw) {
        return raw.strip().replaceAll("\\s+", " ");
    }

    /** Adresse de facturation: each field on one line; a French postal code is 5 digits; the country ISO 3166-1. */
    static PostalAddress address(AccountDtos.AddressRequest raw) {
        String country = raw.country() == null || raw.country().isBlank() ? "FR" : raw.country().strip().toUpperCase();
        if (!country.matches("[A-Z]{2}")) {
            throw ApiException.validation("address.country", "INVALID", "An ISO 3166-1 code, e.g. FR.");
        }
        String postal = raw.postalCode().replaceAll("\\s+", "");
        if ("FR".equals(country) && !postal.matches("[0-9]{5}")) {
            throw ApiException.validation("address.postalCode", "INVALID_POSTAL_CODE", "A French postal code is 5 digits.");
        }
        String line2 = raw.line2() == null || raw.line2().isBlank() ? null : company(raw.line2());
        return new PostalAddress(company(raw.line1()), line2, postal, company(raw.city()), country);
    }

    /** SIREN: 9 digits, Luhn key checked, as INSEE checks it. */
    static String siren(String raw) {
        String digits = SEPARATORS.matcher(raw.strip()).replaceAll("");
        if (!numeric(digits) || digits.length() != 9) {
            throw ApiException.validation("siren", "INVALID_SIREN", "A SIREN is 9 digits.");
        }
        if (!luhn(digits)) {
            throw ApiException.validation("siren", "INVALID_SIREN", "This SIREN fails the Luhn check.");
        }
        return digits;
    }

    /** SIRET: the SIREN plus a 5-character establishment number. Empty means "not provided". */
    static String siret(String raw, String siren) {
        if (raw == null) {
            return null;
        }
        String digits = SEPARATORS.matcher(raw.strip()).replaceAll("");
        if (digits.isEmpty()) {
            return null;
        }
        if (!numeric(digits) || digits.length() != 14) {
            throw ApiException.validation("siret", "INVALID_SIRET", "A SIRET is 14 digits.");
        }
        if (!digits.startsWith(siren)) {
            throw ApiException.validation("siret", "SIRET_MISMATCH", "This SIRET does not start with the SIREN.");
        }
        if (!luhn(digits)) {
            throw ApiException.validation("siret", "INVALID_SIRET", "This SIRET fails the Luhn check.");
        }
        return digits;
    }

    /** N° de TVA intracommunautaire: the French form only. Empty means "not provided". */
    static String vatNumber(String raw) {
        if (raw == null) {
            return null;
        }
        String value = SEPARATORS.matcher(raw).replaceAll("").toUpperCase(Locale.ROOT);
        if (value.isEmpty()) {
            return null;
        }
        if (!VAT_NUMBER.matcher(value).matches()) {
            throw ApiException.validation("vatNumber", "INVALID_VAT",
                    "A French VAT number is FR, a 2-digit key, then the 9-digit SIREN.");
        }
        return value;
    }

    /** Luhn (mod 10): the checksum both SIREN and SIRET carry. */
    static boolean luhn(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 1) {
                digit *= 2;
                sum += digit > 9 ? digit - 9 : digit;
            } else {
                sum += digit;
            }
        }
        return sum % 10 == 0;
    }

    private static boolean numeric(String value) {
        return !value.isEmpty() && value.chars().allMatch(c -> c >= '0' && c <= '9');
    }
}
