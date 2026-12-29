package fr.alex_app.api.billing.invoicing;

import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDMetadata;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.color.PDOutputIntent;
import org.apache.xmpbox.XMPMetadata;
import org.apache.xmpbox.schema.DublinCoreSchema;
import org.apache.xmpbox.schema.PDFAIdentificationSchema;
import org.apache.xmpbox.schema.XMPBasicSchema;
import org.apache.xmpbox.xml.XmpSerializer;
import fr.alex_app.api.account.PostalAddress;

/**
 * Factur-X invoices (CONCEPTION-facturation.md §F10): the CII XML (EN 16931 profile) embedded as `factur-x.xml` in a
 * PDF/A-3 (Liberation Sans embedded, sRGB output intent, Factur-X XMP extension). Built once at issue time.
 */
public final class FacturX {

    /** One invoice line, excluding VAT. */
    public record Line(String description, int quantity, int unitHtCents, int vatRateBp) {
        public int htCents() {
            return unitHtCents * quantity;
        }
    }

    /** A party: company, postal address, SIREN, VAT number (may be null). */
    public record Party(String name, PostalAddress address, String siren, String vatNumber, String extra) {
    }

    /** VAT category of the invoice: S (standard), E (exempt: franchise), AE (reverse charge). */
    public enum Vat {
        S, E, AE
    }

    public record Document(String number, boolean creditNote, String corrects, Instant issuedAt, Party seller,
            Party buyer, List<Line> lines, Vat vat, String vatMention, int totalHtCents, int totalVatCents,
            int totalTtcCents, Instant paidAt, Instant periodStart, Instant periodEnd, List<String> mentions,
            String watermark) {
    }

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(PARIS);
    private static final DateTimeFormatter HUMAN = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(PARIS);

    private FacturX() {
    }

    // ---------------------------------------------------------------- XML (CII, EN 16931)

    /** (pure, tested) */
    public static String xml(Document d) {
        StringBuilder x = new StringBuilder();
        x.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<rsm:CrossIndustryInvoice")
                .append(" xmlns:rsm=\"urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100\"")
                .append(" xmlns:ram=\"urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100\"")
                .append(" xmlns:udt=\"urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100\"")
                .append(" xmlns:qdt=\"urn:un:unece:uncefact:data:standard:QualifiedDataType:100\">\n")
                .append("<rsm:ExchangedDocumentContext><ram:GuidelineSpecifiedDocumentContextParameter>")
                .append("<ram:ID>urn:cen.eu:en16931:2017</ram:ID></ram:GuidelineSpecifiedDocumentContextParameter>")
                .append("</rsm:ExchangedDocumentContext>\n<rsm:ExchangedDocument>").append(tag("ram:ID", d.number()))
                .append(tag("ram:TypeCode", d.creditNote() ? "381" : "380")).append("<ram:IssueDateTime>")
                .append("<udt:DateTimeString format=\"102\">").append(DAY.format(d.issuedAt()))
                .append("</udt:DateTimeString></ram:IssueDateTime>");
        for (String m : d.mentions()) {
            x.append("<ram:IncludedNote>").append(tag("ram:Content", m)).append("</ram:IncludedNote>");
        }
        x.append("</rsm:ExchangedDocument>\n<rsm:SupplyChainTradeTransaction>\n");
        int i = 1;
        for (Line l : d.lines()) {
            x.append("<ram:IncludedSupplyChainTradeLineItem><ram:AssociatedDocumentLineDocument>")
                    .append(tag("ram:LineID", Integer.toString(i++))).append("</ram:AssociatedDocumentLineDocument>")
                    .append("<ram:SpecifiedTradeProduct>").append(tag("ram:Name", l.description()))
                    .append("</ram:SpecifiedTradeProduct><ram:SpecifiedLineTradeAgreement>")
                    .append("<ram:NetPriceProductTradePrice>").append(tag("ram:ChargeAmount", amount(l.unitHtCents())))
                    .append("</ram:NetPriceProductTradePrice></ram:SpecifiedLineTradeAgreement>")
                    .append("<ram:SpecifiedLineTradeDelivery><ram:BilledQuantity unitCode=\"C62\">").append(l.quantity())
                    .append("</ram:BilledQuantity></ram:SpecifiedLineTradeDelivery><ram:SpecifiedLineTradeSettlement>")
                    .append(lineTax(d, l)).append("<ram:SpecifiedTradeSettlementLineMonetarySummation>")
                    .append(tag("ram:LineTotalAmount", amount(l.htCents())))
                    .append("</ram:SpecifiedTradeSettlementLineMonetarySummation></ram:SpecifiedLineTradeSettlement>")
                    .append("</ram:IncludedSupplyChainTradeLineItem>\n");
        }
        x.append("<ram:ApplicableHeaderTradeAgreement>").append(party("ram:SellerTradeParty", d.seller()))
                .append(party("ram:BuyerTradeParty", d.buyer())).append("</ram:ApplicableHeaderTradeAgreement>\n")
                .append("<ram:ApplicableHeaderTradeDelivery/>\n<ram:ApplicableHeaderTradeSettlement>")
                .append(tag("ram:InvoiceCurrencyCode", "EUR")).append("<ram:ApplicableTradeTax>")
                .append(tag("ram:CalculatedAmount", amount(d.totalVatCents()))).append(tag("ram:TypeCode", "VAT"));
        if (d.vat() != Vat.S) {
            x.append(tag("ram:ExemptionReason", d.vatMention()));
        }
        x.append(tag("ram:BasisAmount", amount(d.totalHtCents()))).append(tag("ram:CategoryCode", d.vat().name()))
                .append(tag("ram:RateApplicablePercent", rate(d.vat() == Vat.S ? d.lines().get(0).vatRateBp() : 0)))
                .append("</ram:ApplicableTradeTax>");
        if (d.periodStart() != null && d.periodEnd() != null) {
            x.append("<ram:BillingSpecifiedPeriod><ram:StartDateTime><udt:DateTimeString format=\"102\">")
                    .append(DAY.format(d.periodStart())).append("</udt:DateTimeString></ram:StartDateTime>")
                    .append("<ram:EndDateTime><udt:DateTimeString format=\"102\">")
                    .append(DAY.format(d.periodEnd().minusSeconds(1))).append("</udt:DateTimeString></ram:EndDateTime>")
                    .append("</ram:BillingSpecifiedPeriod>");
        }
        x.append("<ram:SpecifiedTradePaymentTerms>")
                .append(tag("ram:Description", d.paidAt() == null ? "À réception" : "Acquittée le " + HUMAN.format(d.paidAt())))
                .append("</ram:SpecifiedTradePaymentTerms><ram:SpecifiedTradeSettlementHeaderMonetarySummation>")
                .append(tag("ram:LineTotalAmount", amount(d.totalHtCents())))
                .append(tag("ram:TaxBasisTotalAmount", amount(d.totalHtCents())))
                .append("<ram:TaxTotalAmount currencyID=\"EUR\">").append(amount(d.totalVatCents()))
                .append("</ram:TaxTotalAmount>").append(tag("ram:GrandTotalAmount", amount(d.totalTtcCents())))
                .append(tag("ram:TotalPrepaidAmount", amount(d.paidAt() == null ? 0 : d.totalTtcCents())))
                .append(tag("ram:DuePayableAmount", amount(d.paidAt() == null ? d.totalTtcCents() : 0)))
                .append("</ram:SpecifiedTradeSettlementHeaderMonetarySummation>");
        if (d.corrects() != null) {
            x.append("<ram:InvoiceReferencedDocument>").append(tag("ram:IssuerAssignedID", d.corrects()))
                    .append("</ram:InvoiceReferencedDocument>");
        }
        x.append("</ram:ApplicableHeaderTradeSettlement>\n</rsm:SupplyChainTradeTransaction>\n</rsm:CrossIndustryInvoice>\n");
        return x.toString();
    }

    private static String lineTax(Document d, Line l) {
        return "<ram:ApplicableTradeTax>" + tag("ram:TypeCode", "VAT") + tag("ram:CategoryCode", d.vat().name())
                + tag("ram:RateApplicablePercent", rate(d.vat() == Vat.S ? l.vatRateBp() : 0)) + "</ram:ApplicableTradeTax>";
    }

    private static String party(String element, Party p) {
        StringBuilder x = new StringBuilder("<").append(element).append(">").append(tag("ram:Name", p.name()));
        if (p.siren() != null) {
            x.append("<ram:SpecifiedLegalOrganization><ram:ID schemeID=\"0002\">").append(esc(p.siren()))
                    .append("</ram:ID></ram:SpecifiedLegalOrganization>");
        }
        PostalAddress a = p.address();
        x.append("<ram:PostalTradeAddress>");
        if (a != null) {
            x.append(optional("ram:PostcodeCode", a.postalCode())).append(optional("ram:LineOne", a.line1()))
                    .append(optional("ram:LineTwo", a.line2())).append(optional("ram:CityName", a.city()));
        }
        x.append(tag("ram:CountryID", a != null && a.country() != null ? a.country() : "FR"))
                .append("</ram:PostalTradeAddress>");
        if (p.vatNumber() != null && !p.vatNumber().isBlank()) {
            x.append("<ram:SpecifiedTaxRegistration><ram:ID schemeID=\"VA\">").append(esc(p.vatNumber()))
                    .append("</ram:ID></ram:SpecifiedTaxRegistration>");
        }
        return x.append("</").append(element).append(">").toString();
    }

    private static String country(String vat) {
        return vat != null && vat.length() > 2 && Character.isLetter(vat.charAt(0)) ? vat.substring(0, 2) : "FR";
    }

    static String amount(long cents) {
        return BigDecimal.valueOf(cents).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static String rate(int bp) {
        return BigDecimal.valueOf(bp).movePointLeft(2).stripTrailingZeros().toPlainString();
    }

    /** An element only when it has a value (CII: an empty element is invalid). */
    private static String optional(String name, String value) {
        return value == null || value.isBlank() ? "" : tag(name, value);
    }

    private static String tag(String name, String value) {
        return "<" + name + ">" + esc(value) + "</" + name + ">";
    }

    private static String esc(String v) {
        return v == null ? "" : v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    // ---------------------------------------------------------------- PDF/A-3 with the XML embedded

    public static byte[] pdf(Document d) {
        String xml = xml(d);
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType0Font font;
            try (InputStream ttf = FacturX.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
                font = PDType0Font.load(doc, ttf, true);
            }
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream c = new PDPageContentStream(doc, page)) {
                write(c, font, d);
            }
            metadata(doc, d);
            outputIntent(doc);
            attach(doc, xml, d.issuedAt());
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("invoice PDF", e);
        }
    }

    private static void write(PDPageContentStream c, PDType0Font font, Document d) throws IOException {
        float y = 800;
        y = text(c, font, 16, 50, y, (d.creditNote() ? "AVOIR " : "FACTURE ") + d.number());
        y = text(c, font, 10, 50, y, "Date : " + HUMAN.format(d.issuedAt())
                + (d.corrects() != null ? "   —   Avoir sur la facture " + d.corrects() : ""));
        if (d.watermark() != null) {
            y = text(c, font, 14, 50, y - 4, d.watermark());
        }
        y -= 10;
        float top = y;
        y = block(c, font, 50, y, "Vendeur", d.seller());
        float yb = block(c, font, 310, top, "Client", d.buyer());
        y = Math.min(y, yb) - 16;
        y = text(c, font, 10, 50, y, "Désignation");
        text(c, font, 10, 330, y + 14, "Qté");
        text(c, font, 10, 380, y + 14, "PU HT");
        text(c, font, 10, 450, y + 14, "TVA");
        text(c, font, 10, 500, y + 14, "Total HT");
        for (Line l : d.lines()) {
            float row = y;
            y = text(c, font, 9, 50, y, l.description());
            text(c, font, 9, 330, row, Integer.toString(l.quantity()));
            text(c, font, 9, 380, row, euros(l.unitHtCents()));
            text(c, font, 9, 450, row, d.vat() == Vat.S ? rate(l.vatRateBp()) + " %" : "0 %");
            text(c, font, 9, 500, row, euros(l.htCents()));
        }
        y -= 10;
        y = text(c, font, 10, 380, y, "Total HT : " + euros(d.totalHtCents()));
        y = text(c, font, 10, 380, y, "TVA : " + euros(d.totalVatCents()));
        y = text(c, font, 11, 380, y, "Total TTC : " + euros(d.totalTtcCents()));
        if (d.paidAt() != null) {
            y = text(c, font, 10, 380, y, "Acquittée le " + HUMAN.format(d.paidAt()));
        }
        if (d.periodStart() != null && d.periodEnd() != null) {
            y = text(c, font, 9, 50, y - 6, "Période : du " + HUMAN.format(d.periodStart()) + " au "
                    + HUMAN.format(d.periodEnd().minusSeconds(1)));
        }
        y -= 10;
        for (String m : d.mentions()) {
            y = text(c, font, 8, 50, y, m);
        }
    }

    private static float block(PDPageContentStream c, PDType0Font font, float x, float y, String title, Party p)
            throws IOException {
        y = text(c, font, 10, x, y, title);
        y = text(c, font, 9, x, y, p.name());
        for (String line : p.address() == null ? List.<String>of() : p.address().lines()) {
            y = text(c, font, 9, x, y, line);
        }
        if (p.siren() != null) {
            y = text(c, font, 9, x, y, "SIREN " + p.siren());
        }
        if (p.vatNumber() != null && !p.vatNumber().isBlank()) {
            y = text(c, font, 9, x, y, "TVA " + p.vatNumber());
        }
        if (p.extra() != null) {
            for (String e : p.extra().split("\n")) {
                y = text(c, font, 8, x, y, e);
            }
        }
        return y;
    }

    private static float text(PDPageContentStream c, PDType0Font font, float size, float x, float y, String s)
            throws IOException {
        c.beginText();
        c.setFont(font, size);
        c.newLineAtOffset(x, y);
        c.showText(s == null ? "" : s.replace("\t", " "));
        c.endText();
        return y - size - 4;
    }

    private static String euros(long cents) {
        return amount(cents).replace('.', ',') + " €";
    }

    private static void metadata(PDDocument doc, Document d) throws IOException {
        try {
            XMPMetadata xmp = XMPMetadata.createXMPMetadata();
            DublinCoreSchema dc = xmp.createAndAddDublinCoreSchema();
            dc.setTitle((d.creditNote() ? "Avoir " : "Facture ") + d.number());
            dc.addCreator("alex-app.fr");
            XMPBasicSchema basic = xmp.createAndAddXMPBasicSchema();
            Calendar when = GregorianCalendar.from(d.issuedAt().atZone(PARIS));
            basic.setCreateDate(when);
            basic.setModifyDate(when);
            basic.setCreatorTool("alex-app.fr");
            PDFAIdentificationSchema id = xmp.createAndAddPDFAIdentificationSchema();
            id.setPart(3);
            id.setConformance("B");
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            new XmpSerializer().serialize(xmp, raw, true);
            String packet = raw.toString(StandardCharsets.UTF_8).replace("</rdf:RDF>", FACTURX_XMP + "</rdf:RDF>");
            PDMetadata meta = new PDMetadata(doc);
            meta.importXMPMetadata(packet.getBytes(StandardCharsets.UTF_8));
            doc.getDocumentCatalog().setMetadata(meta);
        } catch (Exception e) {
            throw new IOException("XMP", e);
        }
    }

    /** The Factur-X XMP description and its PDF/A extension schema. */
    private static final String FACTURX_XMP = """
            <rdf:Description rdf:about="" xmlns:fx="urn:factur-x:pdfa:CrossIndustryDocument:invoice:1p0#">
              <fx:DocumentType>INVOICE</fx:DocumentType>
              <fx:DocumentFileName>factur-x.xml</fx:DocumentFileName>
              <fx:Version>1.0</fx:Version>
              <fx:ConformanceLevel>EN 16931</fx:ConformanceLevel>
            </rdf:Description>
            <rdf:Description rdf:about="" xmlns:pdfaExtension="http://www.aiim.org/pdfa/ns/extension/"
                xmlns:pdfaSchema="http://www.aiim.org/pdfa/ns/schema#" xmlns:pdfaProperty="http://www.aiim.org/pdfa/ns/property#">
              <pdfaExtension:schemas><rdf:Bag><rdf:li rdf:parseType="Resource">
                <pdfaSchema:schema>Factur-X PDFA Extension Schema</pdfaSchema:schema>
                <pdfaSchema:namespaceURI>urn:factur-x:pdfa:CrossIndustryDocument:invoice:1p0#</pdfaSchema:namespaceURI>
                <pdfaSchema:prefix>fx</pdfaSchema:prefix>
                <pdfaSchema:property><rdf:Seq>
                  <rdf:li rdf:parseType="Resource"><pdfaProperty:name>DocumentFileName</pdfaProperty:name><pdfaProperty:valueType>Text</pdfaProperty:valueType><pdfaProperty:category>external</pdfaProperty:category><pdfaProperty:description>name of the embedded XML invoice file</pdfaProperty:description></rdf:li>
                  <rdf:li rdf:parseType="Resource"><pdfaProperty:name>DocumentType</pdfaProperty:name><pdfaProperty:valueType>Text</pdfaProperty:valueType><pdfaProperty:category>external</pdfaProperty:category><pdfaProperty:description>INVOICE</pdfaProperty:description></rdf:li>
                  <rdf:li rdf:parseType="Resource"><pdfaProperty:name>Version</pdfaProperty:name><pdfaProperty:valueType>Text</pdfaProperty:valueType><pdfaProperty:category>external</pdfaProperty:category><pdfaProperty:description>The actual version of the Factur-X XML schema</pdfaProperty:description></rdf:li>
                  <rdf:li rdf:parseType="Resource"><pdfaProperty:name>ConformanceLevel</pdfaProperty:name><pdfaProperty:valueType>Text</pdfaProperty:valueType><pdfaProperty:category>external</pdfaProperty:category><pdfaProperty:description>The conformance level of the embedded Factur-X data</pdfaProperty:description></rdf:li>
                </rdf:Seq></pdfaSchema:property>
              </rdf:li></rdf:Bag></pdfaExtension:schemas>
            </rdf:Description>
            """;

    private static void outputIntent(PDDocument doc) throws IOException {
        byte[] icc = ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();
        PDOutputIntent intent = new PDOutputIntent(doc, new ByteArrayInputStream(icc));
        intent.setInfo("sRGB IEC61966-2.1");
        intent.setOutputCondition("sRGB IEC61966-2.1");
        intent.setOutputConditionIdentifier("sRGB IEC61966-2.1");
        intent.setRegistryName("http://www.color.org");
        doc.getDocumentCatalog().addOutputIntent(intent);
    }

    private static void attach(PDDocument doc, String xml, Instant issued) throws IOException {
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        PDEmbeddedFile file = new PDEmbeddedFile(doc, new ByteArrayInputStream(bytes));
        file.setSubtype("text/xml");
        file.setSize(bytes.length);
        Calendar when = GregorianCalendar.from(issued.atZone(PARIS));
        file.setCreationDate(when);
        file.setModDate(when);
        PDComplexFileSpecification spec = new PDComplexFileSpecification();
        spec.setFile("factur-x.xml");
        spec.setFileUnicode("factur-x.xml");
        spec.setFileDescription("Factur-X invoice");
        spec.setEmbeddedFile(file);
        spec.setEmbeddedFileUnicode(file);
        spec.getCOSObject().setName(COSName.getPDFName("AFRelationship"), "Data");
        PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
        tree.setNames(Map.of("factur-x.xml", spec));
        PDDocumentNameDictionary names = new PDDocumentNameDictionary(doc.getDocumentCatalog());
        names.setEmbeddedFiles(tree);
        doc.getDocumentCatalog().setNames(names);
        COSArray af = new COSArray();
        af.add(spec);
        doc.getDocumentCatalog().getCOSObject().setItem(COSName.getPDFName("AF"), af);
    }

    /** The mentions required between professionals (seller's terms, VAT, operation category). */
    public static List<String> mentions(String vatMention, boolean vatOnDebits, String lateTerms, String sellerLegal) {
        List<String> m = new ArrayList<>();
        m.add("Catégorie d'opération : prestation de services.");
        if (vatMention != null) {
            m.add(vatMention);
        }
        if (vatOnDebits) {
            m.add("Option pour le paiement de la TVA d'après les débits.");
        }
        m.add(lateTerms);
        m.add(sellerLegal);
        return m;
    }
}
