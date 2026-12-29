package fr.alex_app.api.account;

import static org.hamcrest.Matchers.nullValue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * The billing profile of an account: written by its owner only, stored normalized, replaced as a whole, and gone
 * with the account. The three numbers are the point of the feature, so they are refused before a row is written.
 */
class BillingProfileTests extends IntegrationTest {

    @Test
    void billingNeedsASession() throws Exception {
        mvc.perform(save(null, """
                {"company":"SCP Florent","address":{"line1":"1 place du Palais","postalCode":"75001","city":"Paris"},"siren":"123456782"}"""))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void absentThenSavedThenReadBackNormalized() throws Exception {
        Cookie session = registeredUser(uniqueEmail());
        mvc.perform(get("/account").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.billing").value(nullValue()));

        // typed the way a person types it: spaces, dots, a lower-case VAT prefix, padded blanks
        mvc.perform(save(session, """
                {"company":"  SCP   Florent & Associés ",
                 "address":{"line1":" 18  rue de la   Loi ","line2":"  ","postalCode":" 75 007 ","city":"  Paris "},
                 "siren":"123.456.782","siret":"123 456 782 10001","vatNumber":"fr 72 123 456.782"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.company").value("SCP Florent & Associés"))
                .andExpect(jsonPath("$.address.line1").value("18 rue de la Loi"))
                .andExpect(jsonPath("$.address.line2").value(nullValue()))
                .andExpect(jsonPath("$.address.postalCode").value("75007"))
                .andExpect(jsonPath("$.address.city").value("Paris"))
                .andExpect(jsonPath("$.address.country").value("FR"))
                .andExpect(jsonPath("$.siren").value("123456782"))
                .andExpect(jsonPath("$.siret").value("12345678210001"))
                .andExpect(jsonPath("$.vatNumber").value("FR72123456782"))
                .andExpect(jsonPath("$.updatedAt").exists());

        mvc.perform(get("/account").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.billing.company").value("SCP Florent & Associés"))
                .andExpect(jsonPath("$.billing.siren").value("123456782"))
                .andExpect(jsonPath("$.billing.vatNumber").value("FR72123456782"));
    }

    @Test
    void savingAgainReplacesEverythingAndAnEmptyOptionalFieldClears() throws Exception {
        String email = uniqueEmail();
        Cookie session = registeredUser(email);
        mvc.perform(save(session, """
                {"company":"SCP Florent","address":{"line1":"1 place du Palais","postalCode":"75001","city":"Paris"},"siren":"123456782",
                 "siret":"12345678210001","vatNumber":"FR72123456782"}""")).andExpect(status().isOk());
        mvc.perform(save(session, """
                {"company":"SCP Florent & Fils","address":{"line1":"9 quai des Orfèvres","postalCode":"75001","city":"Paris"},"siren":"123456782",
                 "siret":"","vatNumber":null}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.company").value("SCP Florent & Fils"))
                .andExpect(jsonPath("$.address.line1").value("9 quai des Orfèvres"))
                .andExpect(jsonPath("$.siret").value(nullValue()))
                .andExpect(jsonPath("$.vatNumber").value(nullValue()));

        // one row per account, whatever the number of saves
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM billing_profile WHERE user_id = (SELECT id FROM app_user WHERE email = ?)",
                Integer.class, email)).isEqualTo(1);
    }

    @Test
    void impossibleNumbersAreRejectedFieldByField() throws Exception {
        Cookie session = registeredUser(uniqueEmail());
        mvc.perform(save(session, """
                {"company":"SCP Florent","address":{"line1":"1 place du Palais","postalCode":"75001","city":"Paris"},"siren":"123456789"}"""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("siren"))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_SIREN"));

        mvc.perform(save(session, """
                {"company":"SCP Florent","address":{"line1":"1 place du Palais","postalCode":"75001","city":"Paris"},"siren":"123456782",
                 "siret":"55203253410009"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("siret"))
                .andExpect(jsonPath("$.errors[0].code").value("SIRET_MISMATCH"));

        mvc.perform(save(session, """
                {"company":"SCP Florent","address":{"line1":"1 place du Palais","postalCode":"75001","city":"Paris"},"siren":"123456782",
                 "vatNumber":"DE123456789"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("vatNumber"))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_VAT"));

        mvc.perform(save(session, """
                {"company":"   ","address":{"line1":"1 place du Palais","postalCode":"75001","city":"Paris"},"siren":"123456782"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("company"));

        // nothing was written: a rejection leaves the previous profile alone
        mvc.perform(get("/account").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.billing").value(nullValue()));
    }

    @Test
    void theProfileGoesWithTheAccount() {
        String email = uniqueEmail();
        try {
            Cookie session = registeredUser(email);
            mvc.perform(save(session, """
                    {"company":"SCP Florent","address":{"line1":"1 place du Palais","postalCode":"75001","city":"Paris"},"siren":"123456782"}"""))
                    .andExpect(status().isOk());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        String id = jdbc.queryForObject("SELECT id::text FROM app_user WHERE email = ?", String.class, email);
        jdbc.update("DELETE FROM app_user WHERE id = ?::uuid", id);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM billing_profile WHERE user_id = ?::uuid", Integer.class,
                id)).isZero();
    }

    /** The site's PUT, with a CSRF token and the session cookie when there is one. */
    private static MockHttpServletRequestBuilder save(Cookie session, String json) {
        MockHttpServletRequestBuilder request = put("/account/billing").contentType(MediaType.APPLICATION_JSON)
                .content(json).with(csrf());
        return session == null ? request : request.cookie(session);
    }
}
