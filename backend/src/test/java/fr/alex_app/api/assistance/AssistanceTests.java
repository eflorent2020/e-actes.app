package fr.alex_app.api.assistance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * Remote assistance: the customer asks with consent, the administrators are emailed, an administrator takes the
 * request (logged) and closes it. Nobody else sees or takes it.
 */
class AssistanceTests extends IntegrationTest {

    private static String ask(String id, boolean consent) {
        return """
                {"rustdeskId":"%s","reason":"Le classement des courriels ne marche plus","consent":%s}"""
                .formatted(id, consent);
    }

    @Test
    void needsASessionAndConsentAndAValidId() throws Exception {
        mvc.perform(postJson("/account/assistance", ask("123456789", true))).andExpect(status().isUnauthorized());
        Cookie session = registeredUser(uniqueEmail());
        mvc.perform(postJson("/account/assistance", ask("123456789", false)).cookie(session))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ASSISTANCE_CONSENT_REQUIRED"));
        mvc.perform(postJson("/account/assistance", ask("12 3", true)).cookie(session))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ASSISTANCE_ID_INVALID"));
        mvc.perform(postJson("/account/assistance", ask("1; rm -rf", true)).cookie(session))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ASSISTANCE_ID_INVALID"));
    }

    @Test
    void customerAsksAdminTakesAndCloses() throws Exception {
        String admin = uniqueEmail();
        Cookie console = adminSession(admin);
        String email = uniqueEmail();
        Cookie session = registeredUser(email);
        mvc.perform(get("/account/assistance").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false)) // no client file in the tests
                .andExpect(jsonPath("$.host").value("alex.test"))
                .andExpect(jsonPath("$.requests.length()").value(0));

        String body = mvc.perform(postJson("/account/assistance", ask("123 456 789", true)).cookie(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rustdeskId").value("123456789"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        assertThat(emails(admin, "ASSISTANCE_REQUESTED")).isEqualTo(1);

        // a customer never sees the console, nor takes a request
        mvc.perform(get("/admin/assistance").cookie(session)).andExpect(status().isForbidden());

        mvc.perform(get("/admin/assistance").cookie(console)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + id + "')].open").value(true))
                .andExpect(jsonPath("$[?(@.id == '" + id + "')].email").value(email))
                .andExpect(jsonPath("$[?(@.id == '" + id + "')].link").value("rustdesk://connection/new/123456789"));

        mvc.perform(postJson("/admin/assistance/" + id + "/start", "").cookie(console)).andExpect(status().isOk())
                .andExpect(jsonPath("$.open").value(false)).andExpect(jsonPath("$.startedBy").value(admin));
        mvc.perform(postJson("/admin/assistance/" + id + "/start", "").cookie(console))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ASSISTANCE_NOT_OPEN"));
        // too late to cancel once taken
        mvc.perform(postJson("/account/assistance/" + id + "/cancel", "").cookie(session)).andExpect(status().isNotFound());

        mvc.perform(postJson("/admin/assistance/" + id + "/end", "").cookie(console)).andExpect(status().isOk())
                .andExpect(jsonPath("$.endedAt").exists());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_event WHERE action LIKE 'assistance.%' AND detail->>'request' = ?",
                Integer.class, id)).isEqualTo(2);
    }

    @Test
    void aNewRequestReplacesTheOpenOneAndCancelIsOwnerOnly() throws Exception {
        Cookie session = registeredUser(uniqueEmail());
        String first = JsonPath.read(mvc.perform(postJson("/account/assistance", ask("111111111", true)).cookie(session))
                .andReturn().getResponse().getContentAsString(), "$.id");
        String second = JsonPath.read(mvc.perform(postJson("/account/assistance", ask("222222222", true)).cookie(session))
                .andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(get("/account/assistance").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests[?(@.id == '" + first + "')].cancelledAt").isNotEmpty())
                .andExpect(jsonPath("$.requests[0].id").value(second));

        Cookie other = registeredUser(uniqueEmail());
        mvc.perform(postJson("/account/assistance/" + second + "/cancel", "").cookie(other)).andExpect(status().isNotFound());
        mvc.perform(postJson("/account/assistance/" + second + "/cancel", "").cookie(session))
                .andExpect(status().isNoContent());
    }

    @Test
    void clientDownloadUnavailableWithoutTheFile() throws Exception {
        Cookie session = registeredUser(uniqueEmail());
        mvc.perform(get("/account/assistance/client").cookie(session)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ASSISTANCE_DISABLED"));
    }
}
