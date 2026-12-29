package fr.alex_app.api.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import fr.alex_app.api.IntegrationTest;
import fr.alex_app.api.oauth.AccessTokenIssuer;
import fr.alex_app.api.oauth.GrantRepository;
import jakarta.servlet.http.Cookie;

/**
 * The desktop app writes the account's billing identity (PUT /desktop/v1/billing, resource
 * https://api.alex-app.fr/account): same rules as the site; a token for another resource, or a revoked device, is
 * refused.
 */
class DesktopBillingTests extends IntegrationTest {

    static final String ACCOUNT = "https://api.alex-app.fr/account";
    static final String BODY = """
            {"company":"Cabinet Florent","address":{"line1":"18 rue de la Loi","postalCode":"75007","city":"Paris"},"siren":"732 829 320","siret":"73282932000074","vatNumber":"FR44732829320"}""";

    @Autowired
    AccessTokenIssuer issuer;

    @Autowired
    GrantRepository grants;

    @Autowired
    fr.alex_app.api.config.AlexProperties properties;

    @Test
    void behindTheProxyTheProofNamesThePublicAddress() throws Exception {
        // production: https://api.alex-app.fr/desktop/v1/billing reaches the API as /api/desktop/v1/billing (Caddy);
        // the device signs the public address, which is the issuer followed by the route
        String email = uniqueEmail();
        registeredUser(email, "USER");
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        BackupDevice d = new BackupDevice(issuer, grants, user, "USER");
        String publicUrl = properties.oauth().issuer().replaceAll("/+$", "") + "/desktop/v1/billing";
        mvc.perform(d.signed(HttpMethod.PUT, "/api/desktop/v1/billing", d.token(ACCOUNT, "account:billing"), publicUrl).contextPath("/api")
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());
        // any other address is still refused
        mvc.perform(d.signed(HttpMethod.PUT, "/api/desktop/v1/billing", d.token(ACCOUNT, "account:billing"), "https://elsewhere.example/desktop/v1/billing")
                .contextPath("/api").contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isUnauthorized());
    }

    @Test
    void withoutABillingProfileTheAccountReadsEmpty() throws Exception {
        String email = uniqueEmail();
        registeredUser(email, "USER");
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        BackupDevice d = new BackupDevice(issuer, grants, user, "USER");
        mvc.perform(d.call(HttpMethod.GET, "/desktop/v1/account", ACCOUNT, "account:billing")).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.billing").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void theDesktopAppWritesTheBillingIdentityTheSiteShows() throws Exception {
        String email = uniqueEmail();
        Cookie site = registeredUser(email, "USER");
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        BackupDevice d = new BackupDevice(issuer, grants, user, "USER");

        mvc.perform(d.call(HttpMethod.PUT, "/desktop/v1/billing", ACCOUNT, "account:billing").contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isOk()).andExpect(jsonPath("$.siren").value("732829320"))
                .andExpect(jsonPath("$.company").value("Cabinet Florent"));
        mvc.perform(get("/account").cookie(site)).andExpect(jsonPath("$.billing.siret").value("73282932000074"));
        // and reads it back, with the account's email: a new vault is provisioned from it
        mvc.perform(d.call(HttpMethod.GET, "/desktop/v1/account", ACCOUNT, "account:billing")).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.billing.address.postalCode").value("75007"))
                .andExpect(jsonPath("$.billing.siret").value("73282932000074"));

        // same rules as the site: a wrong SIREN is refused
        mvc.perform(d.call(HttpMethod.PUT, "/desktop/v1/billing", ACCOUNT, "account:billing").contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("732 829 320", "123456789"))).andExpect(status().isBadRequest());
        // a token for the backup is not a token for the account
        mvc.perform(d.call(HttpMethod.PUT, "/desktop/v1/billing").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        // a revoked device is refused at once
        grants.revoke(d.grantId, "USER", Instant.now());
        mvc.perform(d.call(HttpMethod.PUT, "/desktop/v1/billing", ACCOUNT, "account:billing").contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_REVOKED"));
        assertThat(jdbc.queryForObject("SELECT company FROM billing_profile WHERE user_id = ?", String.class, user)).isEqualTo("Cabinet Florent");
    }
}
