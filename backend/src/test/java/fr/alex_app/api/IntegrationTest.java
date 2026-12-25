package fr.alex_app.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;

import jakarta.servlet.http.Cookie;

/**
 * The whole application against a real Postgres (one container and one Spring context for every subclass).
 * Emails stay in the outbox (mail mode disabled): tests read the links from it, as the mailbox would.
 */
@SpringBootTest(properties = {
        "eactes.mail.mode=disabled",
        "eactes.rate-limit.enabled=false",
        "eactes.public-url=https://www.test",
        "eactes.oauth.issuer=https://api.test" })
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    public static final String SESSION = "__Host-eactes_session";
    public static final String PASSWORD = "correct horse battery staple";

    /** Connected as the restricted `eactes` role, as in production (Row Level Security applies to it). */
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0-alpine")
            .withInitScript("integration-instance.sql");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl() + "&currentSchema=eactes");
        registry.add("spring.datasource.username", () -> "eactes");
        registry.add("spring.datasource.password", () -> "eactes");
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    protected static String uniqueEmail() {
        return "user-" + UUID.randomUUID().toString().substring(0, 8) + "@example.fr";
    }

    /** A JSON POST with a valid CSRF token, as the site sends it. */
    protected static MockHttpServletRequestBuilder postJson(String path, String json) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(json).with(csrf());
    }

    protected static Cookie session(MvcResult result) {
        return new Cookie(SESSION, result.getResponse().getCookie(SESSION).getValue());
    }

    /** The token of the last link of this template emailed to this address (what the user clicks). */
    protected String emailedToken(String email, String template) {
        String link = jdbc.queryForObject("""
                SELECT params->>'link' FROM email_outbox WHERE recipient = ? AND template = ? ORDER BY id DESC LIMIT 1""",
                String.class, email, template);
        return link.substring(link.indexOf("token=") + "token=".length());
    }

    protected int emails(String email, String template) {
        return jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE recipient = ? AND template = ?",
                Integer.class, email, template);
    }

    /** Registers, confirms, and returns the session cookie the confirmation sets. */
    protected Cookie registeredUser(String email, String... roles) throws Exception {
        mvc.perform(postJson("/auth/register", """
                {"email":"%s","password":"%s","acceptTerms":true}""".formatted(email, PASSWORD)));
        MvcResult confirmed = mvc.perform(postJson("/auth/verify-email",
                "{\"token\":\"" + emailedToken(email, "VERIFY_EMAIL") + "\"}")).andReturn();
        if (roles.length > 0) {
            jdbc.update("UPDATE app_user SET roles = ?::text[] WHERE email = ?",
                    "{" + String.join(",", roles) + "}", email);
        }
        return session(confirmed);
    }
}
