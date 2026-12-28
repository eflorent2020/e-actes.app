package fr.alex_app.api.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * The official OpenAI SDK (Node) against the API on a real port (CONCEPTION-model-router.md §17 "Compatibilité"):
 * models, completion, stream, a final error. Skipped when `scripts/llm-sdk-compat/node_modules` is missing
 * (`npm ci --prefix scripts/llm-sdk-compat`).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "alex.mail.mode=disabled",
        "alex.rate-limit.enabled=false",
        "alex.public-url=https://www.test",
        "alex.oauth.issuer=https://api.test",
        "alex.admin-mfa.master-key=" + IntegrationTest.OTP_MASTER_KEY,
        "alex.llm.master-key=" + IntegrationTest.OTP_MASTER_KEY,
        "alex.llm.upstream-guard=OFF",
        "alex.llm.enabled=true" })
class SdkCompatibilityTests extends IntegrationTest {

    static final File DIR = new File("../scripts/llm-sdk-compat");
    static FakeProvider fake;

    @LocalServerPort
    int port;

    @BeforeAll
    static void start() throws Exception {
        fake = new FakeProvider();
        fake.chat = body -> body.contains("\"stream\":true") ? FakeProvider.Script.sse(List.of(
                "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Bon\"}}]}\n\n",
                "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"jour\"}}]}\n\n",
                "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":2}}\n\n",
                "data: [DONE]\n\n"), 0)
                : FakeProvider.Script.json(200, """
                        {"id":"c","object":"chat.completion","created":1,"model":"fake-large","choices":[{"index":0,
                        "message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}],
                        "usage":{"prompt_tokens":10,"completion_tokens":2,"total_tokens":12}}""");
    }

    @AfterAll
    static void stop() {
        fake.close();
    }

    @Test
    void theOfficialSdkWorksAgainstTheRouter() throws Exception {
        assumeTrue(new File(DIR, "node_modules/openai").isDirectory(), "npm ci --prefix scripts/llm-sdk-compat");
        jdbc.update("UPDATE llm_model SET enabled = false");
        Cookie admin = adminSession(uniqueEmail());
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String provider = JsonPath.read(mvc.perform(postJson("/admin/llm/providers", """
                {"code":"sdk-%s","displayName":"SDK","legalEntity":"Fake SAS","country":"FR","region":"EU","baseUrl":"%s"}"""
                .formatted(suffix, fake.baseUrl())).cookie(admin)).andReturn().getResponse().getContentAsString(),
                "$.provider.id");
        fake.acceptedKeys.add("sk-sdk-" + suffix);
        mvc.perform(postJson("/admin/llm/providers/" + provider + "/keys",
                "{\"label\":\"k\",\"secret\":\"sk-sdk-" + suffix + "\"}").cookie(admin));
        mvc.perform(patch("/admin/llm/providers/" + provider).cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"));
        mvc.perform(postJson("/admin/llm/models", """
                {"routeId":"sdk-%s","displayName":"SDK","providerId":"%s","upstreamModel":"fake-large","maxOutputTokens":100,
                 "contextWindow":32000,"costInput":1,"costCachedInput":1,"costOutput":1,"enabled":true}"""
                .formatted(suffix, provider)).cookie(admin));
        String email = uniqueEmail();
        registeredUser(email);
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        mvc.perform(postJson("/admin/users/" + user + "/entitlements", "{\"productCode\":\"ia-offert\",\"reason\":\"sdk\"}")
                .cookie(admin));
        jdbc.update("UPDATE llm_plan SET eu_only = false, monthly_budget_micro_eur = 1000000000, requests_per_minute = 1000, concurrent_streams = 50 WHERE code = 'offert'");
        Cookie site = session(mvc.perform(postJson("/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn());
        String key = JsonPath.read(mvc.perform(postJson("/account/llm/keys", "{\"name\":\"sdk\"}").cookie(site))
                .andReturn().getResponse().getContentAsString(), "$.key");

        ProcessBuilder pb = new ProcessBuilder("node", "check.mjs").directory(DIR).redirectErrorStream(true);
        pb.environment().put("BASE_URL", "http://localhost:" + port + "/api/llm/v1");
        pb.environment().put("API_KEY", key);
        Process p = pb.start();
        assertThat(p.waitFor(90, TimeUnit.SECONDS)).isTrue();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(out).as(out).contains("OK");
        assertThat(p.exitValue()).as(out).isZero();
    }
}
