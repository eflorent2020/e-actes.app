package fr.alex_app.api.account;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A postal address as Stripe and Factur-X (CII PostalTradeAddress) take it: street, complement, postal code, city,
 * ISO 3166-1 country. The billing profile is typed in these fields; the seller's address (one block, set by the
 * admins) is read with `parse`.
 */
public record PostalAddress(String line1, String line2, String postalCode, String city, String country) {

    private static final Pattern POSTAL_CITY = Pattern.compile("^(\\d{5})\\s+(.+)$");

    /** The printed lines: street, complement, « 69002 Lyon », the country when not France. */
    public List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add(line1);
        if (line2 != null && !line2.isBlank()) {
            out.add(line2);
        }
        out.add(postalCode + " " + city);
        if (country != null && !"FR".equals(country)) {
            out.add(country);
        }
        return out;
    }

    /** As stored in an order's buyer snapshot (JSON). */
    public Map<String, Object> toMap() {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("line1", line1);
        if (line2 != null) {
            m.put("line2", line2);
        }
        m.put("postalCode", postalCode);
        m.put("city", city);
        m.put("country", country);
        return m;
    }

    /** From a buyer snapshot (`toMap`); null when absent. */
    public static PostalAddress fromMap(Object o) {
        if (!(o instanceof Map<?, ?> m)) {
            return null;
        }
        return new PostalAddress(str(m.get("line1")), str(m.get("line2")), str(m.get("postalCode")), str(m.get("city")),
                str(m.get("country")));
    }

    /**
     * An address block (« 4 rue…\n69002 Lyon »): the last line « 69002 Lyon » gives the postal code and the city, the
     * first the street, the others the complement. (pure, tested)
     */
    public static PostalAddress parse(String block) {
        List<String> lines = new ArrayList<>(
                (block == null ? "" : block).lines().map(String::strip).filter(l -> !l.isEmpty()).toList());
        String postal = null;
        String city = null;
        if (!lines.isEmpty()) {
            Matcher m = POSTAL_CITY.matcher(lines.get(lines.size() - 1));
            if (m.matches()) {
                postal = m.group(1);
                city = m.group(2).strip();
                lines.remove(lines.size() - 1);
            }
        }
        return new PostalAddress(lines.isEmpty() ? null : lines.get(0),
                lines.size() > 1 ? String.join(", ", lines.subList(1, lines.size())) : null, postal, city, "FR");
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
