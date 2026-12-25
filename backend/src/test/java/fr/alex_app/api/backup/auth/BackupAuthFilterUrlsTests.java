package fr.alex_app.api.backup.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** The URLs a DPoP proof may name (htu): as received, and as published (issuer + route). */
class BackupAuthFilterUrlsTests {

    private static MockHttpServletRequest request(String host, int port) {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", "/api/backup/v1/vault");
        r.setContextPath("/api");
        r.setScheme("http");
        r.setServerName(host);
        r.setServerPort(port);
        return r;
    }

    @Test
    void behindTheProxyBothAddressesAreAccepted() {
        // production: Caddy serves https://api.e-actes.app/x as /api/x
        assertThat(BackupAuthFilter.urls(request("api", 8080), "https://api.e-actes.app/"))
                .containsExactlyInAnyOrder("http://api:8080/api/backup/v1/vault", "https://api.e-actes.app/backup/v1/vault");
    }

    @Test
    void issuerCarryingTheContextPathGivesOneAddress() {
        // local stacks and the plugin's end-to-end test: the issuer is http://localhost:39095/api (was a 500: duplicate element)
        assertThat(BackupAuthFilter.urls(request("localhost", 39095), "http://localhost:39095/api"))
                .containsExactly("http://localhost:39095/api/backup/v1/vault");
    }
}
