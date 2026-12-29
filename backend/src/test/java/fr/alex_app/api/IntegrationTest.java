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
        "alex.mail.mode=disabled",
        "alex.rate-limit.enabled=false",
        "alex.public-url=https://www.test",
        "alex.oauth.issuer=https://api.test",
        "alex.admin-mfa.master-key=" + IntegrationTest.OTP_MASTER_KEY,
        "alex.llm.master-key=" + IntegrationTest.OTP_MASTER_KEY,
        "alex.llm.upstream-guard=OFF",
        "alex.llm.enabled=true",
        "alex.billing.provider=fake",
        "alex.billing.fake-allowed=true",
        "alex.billing.webhook-secret=whsec_test",
        "alex.billing.test.provider=fake",
        "alex.billing.test.webhook-secret=whsec_test_channel",
        "alex.billing.master-key=" + IntegrationTest.OTP_MASTER_KEY,
        "alex.assistance.host=alex.test",
        "alex.assistance.key=dGVzdGtleQ==",
        "alex.assistance.client-file=/nonexistent/rustdesk.exe" })
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    public static final String SESSION = "__Host-alex_session";
    public static final String PASSWORD = "correct horse battery staple";
    /** 32 bytes, base64: the TOTP secrets' master key of the tests. */
    public static final String OTP_MASTER_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    /** The TOTP secret (Base32) of each administrator a test enrolled, by email. */
    protected static final java.util.Map<String, String> OTP_SECRETS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Connected as the restricted `alex` role, as in production (Row Level Security applies to it). */
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0-alpine")
            .withInitScript("integration-instance.sql");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl() + "&currentSchema=alex");
        registry.add("spring.datasource.username", () -> "alex");
        registry.add("spring.datasource.password", () -> "alex");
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

    /**
     * An administrator with an active second factor: registers, enrols (CONCEPTION-admin-otp.md) and returns the
     * verified session cookie, with a step-up just done (sensitive actions allowed for 5 minutes).
     */
    protected Cookie adminSession(String email) throws Exception {
        Cookie plain = registeredUser(email, "USER", "ADMIN");
        MvcResult enrolled = mvc.perform(postJson("/auth/otp/enroll", "{\"password\":\"" + PASSWORD + "\"}")
                .cookie(plain)).andReturn();
        String secret = com.jayway.jsonpath.JsonPath.read(enrolled.getResponse().getContentAsString(), "$.secretBase32");
        OTP_SECRETS.put(email, secret);
        MvcResult confirmed = mvc.perform(postJson("/auth/otp/enroll/confirm", "{\"code\":\"" + otpCode(email) + "\"}")
                .cookie(plain)).andReturn();
        if (confirmed.getResponse().getStatus() != 200) {
            throw new IllegalStateException("enrolment failed: " + confirmed.getResponse().getContentAsString());
        }
        return session(confirmed);
    }

    /** A valid code of an enrolled administrator, usable now (the anti-replay step is reset first). */
    protected String otpCode(String email) {
        jdbc.update("UPDATE user_otp SET last_used_step = 0 WHERE user_id = (SELECT id FROM app_user WHERE email = ?)",
                email);
        return fr.alex_app.api.security.otp.Totp.code(fr.alex_app.api.security.otp.Base32.decode(OTP_SECRETS.get(email)),
                java.time.Instant.now());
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
