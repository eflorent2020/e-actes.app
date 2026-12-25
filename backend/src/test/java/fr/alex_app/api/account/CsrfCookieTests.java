package fr.alex_app.api.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.TestPropertySource;

import fr.alex_app.api.IntegrationTest;

/**
 * Own Spring context on purpose: spring-security-test's csrf() (used by the other tests) swaps the CSRF repository of
 * the shared filter chain for a test one that never writes the cookie.
 */
@TestPropertySource(properties = "alex.version=csrf-cookie-test")
class CsrfCookieTests extends IntegrationTest {

    @Test
    void theSiteGetsAReadableCsrfCookie() throws Exception {
        mvc.perform(get("/auth/csrf")).andExpect(status().isNoContent())
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andExpect(cookie().httpOnly("XSRF-TOKEN", false))
                .andExpect(cookie().path("XSRF-TOKEN", "/"))
                .andExpect(cookie().secure("XSRF-TOKEN", true))
                .andExpect(header().string("Cache-Control", "no-store"));
        // any response sets it, not only /auth/csrf
        mvc.perform(get("/account")).andExpect(status().isUnauthorized()).andExpect(cookie().exists("XSRF-TOKEN"));
    }

    /**
     * The site's own flow, with real tokens: a signed-in request keeps the XSRF-TOKEN cookie (no deletion in the
     * response), so the same token serves the next POST. Regression: every authenticated request used to clear it,
     * and /oauth/authorize, right after /oauth/authorize/check, failed with CSRF_FAILED ("session expired").
     */
    @Test
    void aSignedInRequestKeepsTheCsrfToken() throws Exception {
        Cookie xsrf = mvc.perform(get("/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        String email = uniqueEmail();
        mvc.perform(withToken(post("/auth/register"), xsrf, """
                {"email":"%s","password":"%s","acceptTerms":true}""".formatted(email, PASSWORD)))
                .andExpect(status().isAccepted());
        MvcResult confirmed = mvc.perform(withToken(post("/auth/verify-email"), xsrf,
                "{\"token\":\"" + emailedToken(email, "VERIFY_EMAIL") + "\"}")).andReturn();
        Cookie session = session(confirmed);

        for (int i = 0; i < 2; i++) {
            Cookie written = mvc.perform(get("/account").cookie(session, xsrf)).andExpect(status().isOk())
                    .andReturn().getResponse().getCookie("XSRF-TOKEN");
            assertThat(written == null || (written.getMaxAge() != 0 && !written.getValue().isEmpty()))
                    .as("signed-in request %d must not clear the XSRF-TOKEN cookie", i).isTrue();
        }
        mvc.perform(post("/auth/logout").cookie(session, xsrf).header("X-XSRF-TOKEN", xsrf.getValue()))
                .andExpect(status().isNoContent());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder withToken(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, Cookie xsrf,
            String json) {
        return request.cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue()).contentType(MediaType.APPLICATION_JSON)
                .content(json);
    }
}
