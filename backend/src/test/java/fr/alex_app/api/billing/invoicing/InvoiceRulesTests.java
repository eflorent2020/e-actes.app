package fr.alex_app.api.billing.invoicing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import fr.alex_app.api.account.PostalAddress;

/** CONCEPTION-facturation.md §F10: VAT regimes, rounding, the CII XML (EN 16931). */
class InvoiceRulesTests {

    @Test
    void vatCategoryFollowsTheSellersRegimeAndTheBuyersCountry() {
        assertThat(InvoiceService.vatCategory("FRANCHISE", "DE123456789")).isEqualTo(FacturX.Vat.E);
        assertThat(InvoiceService.vatCategory("STANDARD", "DE123456789")).isEqualTo(FacturX.Vat.AE);
        assertThat(InvoiceService.vatCategory("STANDARD", "FR44732829320")).isEqualTo(FacturX.Vat.S);
        assertThat(InvoiceService.vatCategory("STANDARD", null)).isEqualTo(FacturX.Vat.S);
    }

    @Test
    void vatIsRoundedHalfUpToTheCent() {
        assertThat(InvoiceService.vatCents(4900, 2000)).isEqualTo(980);
        assertThat(InvoiceService.vatCents(1, 2000)).isZero();
        assertThat(InvoiceService.vatCents(3, 2000)).isEqualTo(1);
        assertThat(FacturX.amount(123456)).isEqualTo("1234.56");
    }

    @Test
    void theXmlIsWellFormedWithTotalsMentionsAndTheCorrectedInvoice() throws Exception {
        FacturX.Party seller = new FacturX.Party("alex-app SAS", PostalAddress.parse("1 rue du Test\n75001 Paris"), "732829320", "FR44732829320", null);
        FacturX.Party buyer = new FacturX.Party("Cabinet <A&B>", new PostalAddress("2 rue", "Bât. B", "75004", "Paris", "FR"), "552100554", null, null);
        FacturX.Document d = new FacturX.Document("AV2027-000001", true, "F2027-000001", Instant.parse("2027-01-15T10:00:00Z"),
                seller, buyer, List.of(new FacturX.Line("Avoir", 1, 1000, 2000)), FacturX.Vat.S, null, 1000, 200, 1200,
                Instant.parse("2027-01-15T10:00:00Z"), null, null, List.of("Catégorie d'opération : prestation de services."),
                null);
        String xml = FacturX.xml(d);
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        Document doc = f.newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        assertThat(doc.getDocumentElement().getLocalName()).isEqualTo("CrossIndustryInvoice");
        assertThat(xml).contains("<ram:TypeCode>381</ram:TypeCode>").contains("urn:cen.eu:en16931:2017")
                .contains("<ram:IssuerAssignedID>F2027-000001</ram:IssuerAssignedID>")
                .contains("<ram:GrandTotalAmount>12.00</ram:GrandTotalAmount>")
                .contains("<ram:DuePayableAmount>0.00</ram:DuePayableAmount>")
                .contains("Cabinet &lt;A&amp;B&gt;")
                .contains("<ram:PostalTradeAddress><ram:PostcodeCode>75004</ram:PostcodeCode><ram:LineOne>2 rue</ram:LineOne>"
                        + "<ram:LineTwo>Bât. B</ram:LineTwo><ram:CityName>Paris</ram:CityName><ram:CountryID>FR</ram:CountryID>")
                .contains("<ram:PostcodeCode>75001</ram:PostcodeCode><ram:LineOne>1 rue du Test</ram:LineOne><ram:CityName>Paris").contains("<ram:IssueDateTime><udt:DateTimeString format=\"102\">20270115");
        byte[] pdf = FacturX.pdf(d);
        assertThat(new String(pdf, 0, 8, StandardCharsets.US_ASCII)).startsWith("%PDF-");
    }

    @Test
    void theFranchiseMentionIsTheExemptionReason() {
        FacturX.Party p = new FacturX.Party("X", PostalAddress.parse("a"), "732829320", null, null);
        FacturX.Document d = new FacturX.Document("F2027-000002", false, null, Instant.parse("2027-02-01T10:00:00Z"), p, p,
                List.of(new FacturX.Line("Offre", 1, 1900, 2000)), FacturX.Vat.E, "TVA non applicable, art. 293 B du CGI.",
                1900, 0, 1900, null, Instant.parse("2027-01-31T23:00:00Z"), Instant.parse("2027-02-28T23:00:00Z"), List.of(),
                null);
        String xml = FacturX.xml(d);
        assertThat(xml).contains("<ram:CategoryCode>E</ram:CategoryCode>")
                .contains("<ram:ExemptionReason>TVA non applicable, art. 293 B du CGI.</ram:ExemptionReason>")
                .contains("<ram:RateApplicablePercent>0</ram:RateApplicablePercent>")
                .contains("<ram:BillingSpecifiedPeriod>").contains("20270228");
    }
}
