package fr.alex_app.api.billing.invoicing;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.common.AdminEvents;
import fr.alex_app.api.common.ApiException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import fr.alex_app.api.account.PostalAddress;

/**
 * Invoices and credit notes issued by alex-app.fr (CONCEPTION-facturation.md §F10): continuous numbering without
 * gaps per series and year (a locked counter in the issuing transaction), the seller's identity as of the issue
 * date, the buyer's identity frozen at purchase, VAT per the seller's regime, Factur-X built once, immutable.
 */
@Service
public class InvoiceService {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    public record Seller(int id, Instant validFrom, String legalName, String legalForm, String shareCapital,
            String address, String siren, String siret, String rcs, String vatNumber, String vatRegime,
            boolean vatOnDebits, String latePaymentTerms, String contactEmail) {
    }

    public record SellerRequest(Instant validFrom, String legalName, String legalForm, String shareCapital,
            String address, String siren, String siret, String rcs, String vatNumber, String vatRegime,
            Boolean vatOnDebits, String latePaymentTerms, String contactEmail) {
    }

    public record InvoiceRow(UUID id, String number, String kind, UUID userId, UUID orderId, UUID subscriptionId,
            UUID correctsInvoiceId, int totalHtCents, int totalVatCents, int totalTtcCents, Instant issuedAt,
            Instant paidAt, Instant periodStart, Instant periodEnd, String einvoiceStatus) {
    }

    /**
     * What to invoice: lines HT at their price's VAT rate. `live` false: a purchase of the test channel, numbered in
     * its own series (TEST-F…), marked on the PDF, never transmitted, deletable with the test data.
     */
    public record Request(UUID userId, UUID orderId, UUID subscriptionId, Map<String, Object> buyer,
            List<FacturX.Line> lines, Instant paidAt, Instant periodStart, Instant periodEnd, boolean live) {
    }

    static final String TEST_WATERMARK = "DOCUMENT DE TEST — sans valeur, aucun paiement réel";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final AdminEvents events;
    private final Clock clock;

    public InvoiceService(JdbcClient jdbc, JsonMapper json, AdminEvents events, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.events = events;
        this.clock = clock;
    }

    // --- the seller

    public Optional<Seller> seller(Instant at) {
        return jdbc.sql("SELECT * FROM billing_seller WHERE valid_from <= :at ORDER BY valid_from DESC LIMIT 1")
                .param("at", ts(at)).query(this::mapSeller).optional();
    }

    public List<Seller> sellers() {
        return jdbc.sql("SELECT * FROM billing_seller ORDER BY valid_from DESC").query(this::mapSeller).list();
    }

    @Transactional
    public Seller addSeller(UUID admin, SellerRequest r) {
        Instant now = clock.instant();
        Instant from = r.validFrom() == null ? now : r.validFrom();
        List<ApiException.FieldError> errors = new ArrayList<>();
        require(errors, "legalName", r.legalName());
        require(errors, "legalForm", r.legalForm());
        require(errors, "address", r.address());
        require(errors, "latePaymentTerms", r.latePaymentTerms());
        require(errors, "contactEmail", r.contactEmail());
        if (r.siren() == null || !r.siren().replaceAll("\\s", "").matches("\\d{9}")) {
            errors.add(new ApiException.FieldError("siren", "INVALID", "9 digits."));
        }
        if (!"STANDARD".equals(r.vatRegime()) && !"FRANCHISE".equals(r.vatRegime())) {
            errors.add(new ApiException.FieldError("vatRegime", "INVALID", "STANDARD or FRANCHISE."));
        }
        if ("STANDARD".equals(r.vatRegime()) && (r.vatNumber() == null || r.vatNumber().isBlank())) {
            errors.add(new ApiException.FieldError("vatNumber", "REQUIRED", "A VAT number when VAT is charged."));
        }
        if (from.isBefore(now.minusSeconds(60))) {
            errors.add(new ApiException.FieldError("validFrom", "IN_THE_PAST", "A version applies from now on."));
        }
        if (!errors.isEmpty()) {
            throw ApiException.validation(errors);
        }
        int id = jdbc.sql("""
                INSERT INTO billing_seller (valid_from, legal_name, legal_form, share_capital, address, siren, siret, rcs,
                    vat_number, vat_regime, vat_on_debits, late_payment_terms, contact_email, created_by)
                VALUES (:from, :name, :form, :capital, :address, :siren, :siret, :rcs, :vat, :regime, :debits, :terms,
                    :email, :admin) RETURNING id""")
                .param("from", ts(from)).param("name", r.legalName().strip()).param("form", r.legalForm().strip())
                .param("capital", r.shareCapital()).param("address", r.address().strip())
                .param("siren", r.siren().replaceAll("\\s", "")).param("siret", r.siret()).param("rcs", r.rcs())
                .param("vat", r.vatNumber()).param("regime", r.vatRegime()).param("debits", Boolean.TRUE.equals(r.vatOnDebits()))
                .param("terms", r.latePaymentTerms().strip()).param("email", r.contactEmail().strip()).param("admin", admin)
                .query(Integer.class).single();
        events.record(admin, "billing-seller", "SELLER_VERSION_ADDED", Map.of("id", id, "validFrom", from.toString()), now);
        return sellers().stream().filter(s -> s.id() == id).findFirst().orElseThrow();
    }

    /** A specimen with the current seller: no number taken, a watermark. */
    public byte[] specimen() {
        Seller s = seller(clock.instant()).orElseThrow(InvoiceService::notConfigured);
        Map<String, Object> buyer = Map.of("company", "Cabinet Exemple",
                "address", new PostalAddress("1 rue de l'Exemple", null, "75001", "Paris", "FR").toMap(),
                "siren", "732829320", "vatNumber", "FR44732829320");
        FacturX.Document d = document(s, "SPECIMEN", false, null, clock.instant(), buyer,
                List.of(new FacturX.Line("Assistant IA — Essentiel, abonnement mensuel", 1, 4900, 2000)), clock.instant(),
                null, null, "SPÉCIMEN — sans valeur");
        return FacturX.pdf(d);
    }

    // --- issuing

    /** An invoice paid now (an order, a subscription period, a prorated upgrade). */
    public InvoiceRow issue(Request r) {
        return create("INVOICE", r, null);
    }

    /** A credit note on an invoice, for `amountTtcCents` (a refund, a lost dispute, an admin's gesture). */
    public InvoiceRow creditNote(UUID invoiceId, int amountTtcCents, String reason) {
        InvoiceRow original = find(invoiceId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such invoice."));
        int already = jdbc.sql("SELECT COALESCE(sum(total_ttc_cents), 0) FROM invoice WHERE corrects_invoice_id = :i")
                .param("i", invoiceId).query(Integer.class).single();
        if (amountTtcCents < 1 || already + amountTtcCents > original.totalTtcCents()) {
            throw ApiException.validation("amountCents", "OUT_OF_BOUNDS",
                    "Between 1 and what the invoice still holds (" + (original.totalTtcCents() - already) + " cents).");
        }
        Map<String, Object> buyer = buyer(invoiceId);
        int rate = original.totalHtCents() == 0 ? 0
                : (int) Math.round(original.totalVatCents() * 10_000.0 / original.totalHtCents());
        int ht = (int) Math.round(amountTtcCents * 10_000.0 / (10_000 + rate));
        String description = "Avoir sur la facture " + original.number() + (reason == null ? "" : " — " + reason);
        boolean live = jdbc.sql("SELECT livemode FROM invoice WHERE id = :i").param("i", invoiceId)
                .query(Boolean.class).single();
        Request r = new Request(original.userId(), original.orderId(), original.subscriptionId(), buyer,
                List.of(new FacturX.Line(description, 1, ht, rate)), clock.instant(), null, null, live);
        return create("CREDIT_NOTE", r, original);
    }

    private InvoiceRow create(String kind, Request r, InvoiceRow corrects) {
        Instant now = clock.instant();
        Seller s = seller(now).orElseThrow(InvoiceService::notConfigured);
        String series = (r.live() ? "" : "T") + (kind.equals("INVOICE") ? "F" : "AV");
        String number = (r.live() ? "" : "TEST-") + next(series, now).substring(r.live() ? 0 : 1);
        FacturX.Document d = document(s, number, kind.equals("CREDIT_NOTE"), corrects == null ? null : corrects.number(),
                now, r.buyer(), r.lines(), r.paidAt(), r.periodStart(), r.periodEnd(), r.live() ? null : TEST_WATERMARK);
        byte[] pdf = FacturX.pdf(d);
        UUID id = jdbc.sql("""
                INSERT INTO invoice (number, kind, user_id, order_id, subscription_id, corrects_invoice_id, seller_id,
                    buyer_snapshot, lines, total_ht_cents, total_vat_cents, total_ttc_cents, vat_mention, issued_at,
                    paid_at, period_start, period_end, pdf, pdf_sha256, livemode)
                VALUES (:number, :kind, :user, :order, :sub, :corrects, :seller, CAST(:buyer AS jsonb), CAST(:lines AS jsonb),
                    :ht, :vat, :ttc, :mention, :now, :paid, :ps, :pe, :pdf, :sha, :live) RETURNING id""")
                .param("number", number).param("kind", kind).param("user", r.userId()).param("order", r.orderId())
                .param("sub", r.subscriptionId()).param("corrects", corrects == null ? null : corrects.id())
                .param("seller", s.id()).param("buyer", json.writeValueAsString(r.buyer()))
                .param("lines", json.writeValueAsString(r.lines())).param("ht", d.totalHtCents())
                .param("vat", d.totalVatCents()).param("ttc", d.totalTtcCents()).param("mention", d.vatMention())
                .param("now", ts(now)).param("paid", ts(r.paidAt())).param("ps", ts(r.periodStart()))
                .param("pe", ts(r.periodEnd())).param("pdf", pdf).param("sha", sha256(pdf)).param("live", r.live()).query(UUID.class).single();
        return find(id).orElseThrow();
    }

    /** The document: VAT per the seller's regime and the buyer's country, mentions, totals. (pure parts tested) */
    FacturX.Document document(Seller s, String number, boolean creditNote, String corrects, Instant issued,
            Map<String, Object> buyer, List<FacturX.Line> lines, Instant paidAt, Instant periodStart, Instant periodEnd,
            String watermark) {
        FacturX.Vat vat = vatCategory(s.vatRegime(), str(buyer.get("vatNumber")));
        String mention = switch (vat) {
            case E -> "TVA non applicable, art. 293 B du CGI.";
            case AE -> "Autoliquidation : TVA due par le preneur (art. 283-2 du CGI, art. 196 de la directive 2006/112/CE).";
            case S -> null;
        };
        int ht = 0;
        int tva = 0;
        for (FacturX.Line l : lines) {
            ht += l.htCents();
            tva += vat == FacturX.Vat.S ? vatCents(l.htCents(), l.vatRateBp()) : 0;
        }
        String legal = s.legalName() + ", " + s.legalForm() + (s.shareCapital() != null ? " au capital de " + s.shareCapital() : "")
                + ", SIREN " + s.siren() + (s.rcs() != null ? ", " + s.rcs() : "") + ". Contact : " + s.contactEmail();
        FacturX.Party seller = new FacturX.Party(s.legalName(), PostalAddress.parse(s.address()), s.siren(), s.vatNumber(),
                s.siret() == null ? null : "SIRET " + s.siret());
        FacturX.Party client = new FacturX.Party(str(buyer.get("company")), PostalAddress.fromMap(buyer.get("address")),
                str(buyer.get("siren")), str(buyer.get("vatNumber")), buyer.get("siret") == null ? null : "SIRET " + buyer.get("siret"));
        return new FacturX.Document(number, creditNote, corrects, issued, seller, client, lines, vat, mention, ht, tva,
                ht + tva, paidAt, periodStart, periodEnd,
                FacturX.mentions(mention, s.vatOnDebits(), s.latePaymentTerms(), legal), watermark);
    }

    /** Franchise: exempt; a buyer with a VAT number of another EU State: reverse charge; else standard. (pure, tested) */
    static FacturX.Vat vatCategory(String regime, String buyerVat) {
        if ("FRANCHISE".equals(regime)) {
            return FacturX.Vat.E;
        }
        if (buyerVat != null && buyerVat.length() > 2 && !buyerVat.startsWith("FR") && Character.isLetter(buyerVat.charAt(0))) {
            return FacturX.Vat.AE;
        }
        return FacturX.Vat.S;
    }

    /** Half up to the cent. (pure, tested) */
    static int vatCents(int htCents, int rateBp) {
        return (int) ((htCents * (long) rateBp + 5_000) / 10_000);
    }

    /** The next number of a series: the counter row is locked until the end of the issuing transaction. */
    private String next(String series, Instant now) {
        int year = now.atZone(PARIS).getYear();
        jdbc.sql("INSERT INTO invoice_sequence (series, year) VALUES (:s, :y) ON CONFLICT DO NOTHING")
                .param("s", series).param("y", year).update();
        int n = jdbc.sql("""
                UPDATE invoice_sequence SET last_number = last_number + 1 WHERE series = :s AND year = :y
                RETURNING last_number""").param("s", series).param("y", year).query(Integer.class).single();
        return series + year + "-" + String.format("%06d", n);
    }

    // --- reading

    public Optional<InvoiceRow> find(UUID id) {
        return jdbc.sql("SELECT * FROM invoice WHERE id = :id").param("id", id).query(this::row).optional();
    }

    public Optional<InvoiceRow> forOrder(UUID orderId) {
        return jdbc.sql("SELECT * FROM invoice WHERE order_id = :o AND kind = 'INVOICE' ORDER BY issued_at LIMIT 1")
                .param("o", orderId).query(this::row).optional();
    }

    public Optional<InvoiceRow> lastForSubscription(UUID subscriptionId) {
        return jdbc.sql("SELECT * FROM invoice WHERE subscription_id = :s AND kind = 'INVOICE' ORDER BY issued_at DESC LIMIT 1")
                .param("s", subscriptionId).query(this::row).optional();
    }

    public List<InvoiceRow> forUser(UUID userId) {
        return jdbc.sql("SELECT * FROM invoice WHERE user_id = :u ORDER BY issued_at DESC").param("u", userId)
                .query(this::row).list();
    }

    /** What a list shows beside the amounts: the lines' descriptions, and the invoice a credit note corrects. */
    public record Summary(String subject, UUID correctsInvoiceId, String correctsNumber) {
    }

    public Map<UUID, Summary> summariesForUser(UUID userId) {
        Map<UUID, Summary> out = new java.util.HashMap<>();
        jdbc.sql("""
                SELECT i.id, i.corrects_invoice_id, c.number AS corrects_number,
                       (SELECT string_agg(x.line->>'description', ' · ' ORDER BY x.ord)
                        FROM jsonb_array_elements(i.lines) WITH ORDINALITY AS x(line, ord)) AS subject
                FROM invoice i LEFT JOIN invoice c ON c.id = i.corrects_invoice_id
                WHERE i.user_id = :u""").param("u", userId)
                .query(rs -> {
                    out.put(rs.getObject("id", UUID.class), new Summary(rs.getString("subject"),
                            rs.getObject("corrects_invoice_id", UUID.class), rs.getString("corrects_number")));
                });
        return out;
    }

    public List<InvoiceRow> search(Instant from, Instant to, String kind, UUID userId) {
        return jdbc.sql("""
                SELECT * FROM invoice WHERE issued_at >= :from AND issued_at < :to
                  AND (CAST(:kind AS text) IS NULL OR kind = :kind) AND (CAST(:u AS uuid) IS NULL OR user_id = :u)
                ORDER BY issued_at DESC LIMIT 1000""")
                .param("from", ts(from)).param("to", ts(to)).param("kind", kind).param("u", userId).query(this::row).list();
    }

    /** The accountant's export: one line per live invoice or credit note (CSV, `;`, amounts in euros). */
    public String accountingCsv(Instant from, Instant to) {
        StringBuilder csv = new StringBuilder("number;kind;issued_at;buyer;siren;vat_number;ht;vat;ttc;corrects;paid_at\n");
        jdbc.sql("""
                SELECT i.number, i.kind, i.issued_at, i.buyer_snapshot->>'company' AS buyer,
                       i.buyer_snapshot->>'siren' AS siren, i.buyer_snapshot->>'vatNumber' AS vat_number,
                       i.total_ht_cents, i.total_vat_cents, i.total_ttc_cents, c.number AS corrects, i.paid_at
                FROM invoice i LEFT JOIN invoice c ON c.id = i.corrects_invoice_id
                WHERE i.livemode AND i.issued_at >= :from AND i.issued_at < :to ORDER BY i.number""")
                .param("from", ts(from)).param("to", ts(to)).query((rs, n) -> {
                    csv.append(rs.getString("number")).append(';').append(rs.getString("kind")).append(';')
                            .append(instant(rs, "issued_at")).append(';').append(cell(rs.getString("buyer"))).append(';')
                            .append(cell(rs.getString("siren"))).append(';').append(cell(rs.getString("vat_number")))
                            .append(';').append(euros(rs.getInt("total_ht_cents"))).append(';')
                            .append(euros(rs.getInt("total_vat_cents"))).append(';')
                            .append(euros(rs.getInt("total_ttc_cents"))).append(';')
                            .append(cell(rs.getString("corrects"))).append(';')
                            .append(instant(rs, "paid_at") == null ? "" : instant(rs, "paid_at")).append('\n');
                    return null;
                }).list();
        return csv.toString();
    }

    private static String cell(String v) {
        return v == null ? "" : v.replace(';', ',').replace('\n', ' ');
    }

    private static String euros(int cents) {
        return java.math.BigDecimal.valueOf(cents).movePointLeft(2).toPlainString();
    }

    public byte[] pdf(UUID id) {
        return jdbc.sql("SELECT pdf FROM invoice WHERE id = :id").param("id", id).query((rs, n) -> rs.getBytes(1))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such invoice."));
    }

    /** Gaps in the numbering of each legal series and year (should be empty); the test series are not legal. */
    public List<Map<String, Object>> sequenceCheck() {
        return jdbc.sql("""
                WITH n AS (SELECT left(number, 1) AS series, substring(number from '^[A-Z]+([0-9]{4})')::int AS year,
                                  substring(number from '-([0-9]+)$')::int AS no FROM invoice WHERE livemode)
                SELECT series, year, count(*) AS issued, max(no) AS last, max(no) - count(*) AS gaps
                FROM n GROUP BY series, year ORDER BY year, series""").query().listOfRows();
    }

    public Map<String, Object> buyer(UUID invoiceId) {
        String raw = jdbc.sql("SELECT buyer_snapshot::text FROM invoice WHERE id = :i").param("i", invoiceId)
                .query(String.class).single();
        return json.readValue(raw, MAP);
    }

    private InvoiceRow row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new InvoiceRow(rs.getObject("id", UUID.class), rs.getString("number"), rs.getString("kind"),
                rs.getObject("user_id", UUID.class), rs.getObject("order_id", UUID.class),
                rs.getObject("subscription_id", UUID.class), rs.getObject("corrects_invoice_id", UUID.class),
                rs.getInt("total_ht_cents"), rs.getInt("total_vat_cents"), rs.getInt("total_ttc_cents"),
                instant(rs, "issued_at"), instant(rs, "paid_at"), instant(rs, "period_start"), instant(rs, "period_end"),
                rs.getString("einvoice_status"));
    }

    private Seller mapSeller(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Seller(rs.getInt("id"), instant(rs, "valid_from"), rs.getString("legal_name"), rs.getString("legal_form"),
                rs.getString("share_capital"), rs.getString("address"), rs.getString("siren"), rs.getString("siret"),
                rs.getString("rcs"), rs.getString("vat_number"), rs.getString("vat_regime"), rs.getBoolean("vat_on_debits"),
                rs.getString("late_payment_terms"), rs.getString("contact_email"));
    }

    public static ApiException notConfigured() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BILLING_NOT_CONFIGURED",
                "The seller's identity is not set yet: purchases are closed.");
    }

    private static void require(List<ApiException.FieldError> errors, String field, String value) {
        if (value == null || value.isBlank()) {
            errors.add(new ApiException.FieldError(field, "REQUIRED", "Required."));
        }
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

}
