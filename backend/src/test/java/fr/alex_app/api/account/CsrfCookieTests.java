package fr.alex_app.api.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import fr.alex_app.api.IntegrationTest;

/**
 * Own Spring context on purpose: spring-security-test's csrf() (used by the other tests) swaps the CSRF repository of
 * the shared filter chain for a test one that never writes the cookie.
 */
@TestPropertySource(properties = "eactes.version=csrf-cookie-test")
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
}
