package fr.alex_app.api.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

/** CONCEPTION-model-router.md §4, §5.5, §5.6, §6, §17 "Relais", "Information du client". */
class RouterTests extends IntegrationTest {

    static FakeProvider a;
    static FakeProvider b;
    static final JsonMapper JSON = JsonMapper.builder().build();

    Cookie admin;
    String key;
    String suffix;
    String routeA;
    String routeB;
    String providerA;
    String keyA1;

    @BeforeAll
    static void start() throws Exception {
        a = new FakeProvider();
        b = new FakeProvider();
    }

    @AfterAll
    static void stop() {
        a.close();
        b.close();
    }

    /** Fresh routes for every test: they go after every existing rank, and older test routes are disabled. */
    @BeforeEach
    void routes() throws Exception {
        jdbc.update("UPDATE llm_model SET enabled = false");
        jdbc.update("UPDATE llm_provider SET enabled = false");
        admin = adminSession(uniqueEmail());
        suffix = UUID.randomUUID().toString().substring(0, 6);
        providerA = provider("a-" + suffix, a, "EU");
        String providerB = provider("b-" + suffix, b, "US");
        keyA1 = key(providerA, "bad-" + suffix, false);
        key(providerA, "good-a-" + suffix, true);
        key(providerB, "good-b-" + suffix, true);
        enable(providerA);
        enable(providerB);
        routeA = route("ra-" + suffix, providerA, "fake-large", "[\"low\",\"medium\",\"high\"]", "\"medium\"");
        routeB = route("rb-" + suffix, providerB, "fake-small", "[]", "null");
        String email = uniqueEmail();
        registeredUser(email);
        UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
        mvc.perform(postJson("/admin/users/" + user + "/entitlements",
                "{\"productCode\":\"ia-offert\",\"reason\":\"test\"}").cookie(admin)).andExpect(status().isCreated());
        // the plan of these tests is not EU-only, except where a test says so
        jdbc.update("UPDATE llm_plan SET eu_only = false, monthly_budget_micro_eur = 1000000000, requests_per_minute = 1000, concurrent_streams = 50 WHERE code = 'offert'");
        Cookie site = session(mvc.perform(postJson("/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn());
        key = JsonPath.read(mvc.perform(postJson("/account/llm/keys", "{\"name\":\"t\"}").cookie(site)).andReturn()
                .getResponse().getContentAsString(), "$.key");
        a.received.clear();
        b.received.clear();
        a.chat = defaultChat();
        b.chat = defaultChat();
    }

    private static java.util.function.Function<String, FakeProvider.Script> defaultChat() {
        return body -> FakeProvider.Script.json(200, """
                {"id":"cmpl-1","object":"chat.completion","model":"fake-large","choices":[{"index":0,
                "message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":10,"completion_tokens":2,"total_tokens":12}}""");
    }

    @Test
    void aCompletionGoesToTheDefaultRouteRewrittenForIt() throws Exception {
        mvc.perform(chat("{\"model\":\"auto\",\"messages\":[{\"role\":\"user\",\"content\":\"Bonjour\"}],"
                + "\"max_tokens\":99999,\"frequency_penalty\":0.1,\"secret_field\":1,\"user\":\"me@example.fr\"}"))
                .andExpect(status().isOk()).andExpect(header().string("x-alex-route", routeA))
                .andExpect(header().string("x-alex-reasoning-effort", "medium"))
                .andExpect(header().string("x-should-retry", "false"))
                .andExpect(header().exists("x-request-id"))
                .andExpect(jsonPath("$.model").value("fake-large"))
                .andExpect(jsonPath("$.choices[0].message.content").value("OK"));
        Map<String, Object> sent = JSON.readValue(a.received.getLast().body(), Map.class);
        assertThat(sent).containsEntry("model", "fake-large").containsEntry("max_tokens", 1000)
                .containsEntry("reasoning_effort", "medium").containsEntry("safe", true)
                .containsKey("frequency_penalty").doesNotContainKey("secret_field");
        assertThat((String) sent.get("user")).startsWith("u_").doesNotContain("example");
        // the provider key is the router's, never the client's
        assertThat(a.received.getLast().authorization()).isEqualTo("Bearer good-a-" + suffix);
        mvc.perform(chat("{\"model\":\"" + routeA + "\",\"reasoning_effort\":\"xhigh\",\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("invalid_reasoning_effort"));
        mvc.perform(chat("{\"model\":\"nope\",\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error.code").value("model_not_found"));
        mvc.perform(chat("{\"messages\":[]}")).andExpect(status().isBadRequest());
        mvc.perform(chat("{\"n\":2,\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}")).andExpect(status().isBadRequest());
    }

    @Test
    void modelsShowsWhatTheClientMaySeeAndNothingInternal() throws Exception {
        String body = mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key))
                .andExpect(status().isOk()).andExpect(jsonPath("$.object").value("list"))
                .andExpect(jsonPath("$.data[0].id").value(routeA)).andExpect(jsonPath("$.data[0].alex_default").value(true))
                .andExpect(jsonPath("$.data[0].alex_upstream_model").value("fake-large"))
                .andExpect(jsonPath("$.data[0].alex_region").value("EU"))
                .andExpect(jsonPath("$.data[0].alex_price_eur_per_mtok.input").value(2.6))
                .andExpect(jsonPath("$.data[1].alex_region").value("US"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("cost").doesNotContain("margin").doesNotContain("secret").doesNotContain("good-a");
        // EU only: the US route disappears and is refused
        jdbc.update("UPDATE llm_plan SET eu_only = true WHERE code = 'offert'");
        mvc.perform(get("/llm/v1/models").header("Authorization", "Bearer " + key))
                .andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(chat("{\"model\":\"" + routeB + "\",\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("region_not_allowed"));
    }

    @Test
    void failoverGoesKeyThenRouteAndOnlyWhenAllowed() throws Exception {
        // the first key of provider A is refused (401): the second key answers, same route
        mvc.perform(chat("{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}")).andExpect(status().isOk())
                .andExpect(header().string("x-alex-route", routeA)).andExpect(header().string("x-alex-attempts", "2"));
        mvc.perform(get("/admin/llm/health").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + keyA1 + "')].quarantinedUntil").isNotEmpty());
        // provider A is down (500): the next route answers
        a.chat = body -> FakeProvider.Script.json(500, "{\"error\":{\"message\":\"down\"}}");
        mvc.perform(chat("{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}")).andExpect(status().isOk())
                .andExpect(header().string("x-alex-route", routeB)).andExpect(header().string("x-alex-failover-from", "auto"));
        // the client refuses failover: the error, no retry advised
        mvc.perform(chat("{\"model\":\"" + routeA + "\",\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}")
                .header("x-alex-failover", "off")).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("upstream_error"))
                .andExpect(header().string("x-should-retry", "false"));
        // the provider's own refusal of the request is relayed, without failover
        a.chat = body -> FakeProvider.Script.json(400, "{\"error\":{\"message\":\"bad\",\"code\":\"context_length_exceeded\"}}");
        mvc.perform(post("/admin/llm/models/" + id(routeA) + "/health/reset").cookie(admin).with(csrf()));
        mvc.perform(chat("{\"model\":\"" + routeA + "\",\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("context_length_exceeded"));
    }

    @Test
    void streamsDropTheUsageChunkUnlessAskedAndKeepTheConnectionAlive() throws Exception {
        a.chat = body -> FakeProvider.Script.sse(List.of(
                "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Bon\"}}]}\n\n",
                "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"jour\"}}]}\n\n",
                "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":2}}\n\n",
                "data: [DONE]\n\n"), 0);
        String plain = stream("{\"stream\":true,\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}");
        assertThat(plain).contains("Bon").contains("jour").contains("[DONE]").doesNotContain("usage");
        Map<String, Object> sent = JSON.readValue(a.received.getLast().body(), Map.class);
        assertThat(sent).containsEntry("stream", true).containsEntry("stream_options", Map.of("include_usage", true));
        String asked = stream("{\"stream\":true,\"stream_options\":{\"include_usage\":true},"
                + "\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}");
        assertThat(asked).contains("\"usage\"");

        // a silent provider: keep-alive comments until it speaks
        mvc.perform(patch("/admin/settings").cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"llm.sse-keepalive\":\"PT5S\"}")).andExpect(status().isOk());
        a.chat = body -> FakeProvider.Script.sse(List.of(
                "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"tard\"}}]}\n\n", "data: [DONE]\n\n"), 6_000);
        try {
            String slow = stream("{\"stream\":true,\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}");
            assertThat(slow).contains(": keep-alive").contains("tard");
        } finally {
            mvc.perform(patch("/admin/settings").cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"llm.sse-keepalive\":null}"));
        }
    }

    @Test
    void adminsTestARouteAndSimulateTheRouting() throws Exception {
        mvc.perform(postJson("/admin/llm/models/" + id(routeA) + "/test", "{}").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.reply").value("OK"))
                .andExpect(jsonPath("$.usage.prompt").value(10)).andExpect(jsonPath("$.billedMicroEur").value(42));
        mvc.perform(postJson("/admin/llm/routing/simulate", "{\"plan\":\"offert\",\"model\":\"auto\"}").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.candidates[0].routeId").value(routeA))
                .andExpect(jsonPath("$.candidates[1].routeId").value(routeB));
        jdbc.update("UPDATE llm_plan SET eu_only = true WHERE code = 'offert'");
        mvc.perform(postJson("/admin/llm/routing/simulate", "{\"plan\":\"offert\",\"model\":\"auto\"}").cookie(admin))
                .andExpect(jsonPath("$.candidates.length()").value(1))
                .andExpect(jsonPath("$.excluded[?(@.routeId == '" + routeB + "')].reason").value("REGION"));
        jdbc.update("UPDATE llm_plan SET eu_only = false WHERE code = 'offert'");
    }

    // --- helpers

    private MockHttpServletRequestBuilder chat(String body) {
        return post("/llm/v1/chat/completions").header("Authorization", "Bearer " + key)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String stream(String body) throws Exception {
        return mvc.perform(chat(body)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("text/event-stream")))
                .andReturn().getResponse().getContentAsString();
    }

    private String provider(String code, FakeProvider fake, String region) throws Exception {
        String body = """
                {"code":"%s","displayName":"Prestataire %s","legalEntity":"Fake SAS","country":"FR","region":"%s",
                 "baseUrl":"%s","timeoutHeadersSeconds":5,"timeoutFirstByteSeconds":20,"timeoutIdleSeconds":20}"""
                .formatted(code, code, region, fake.baseUrl());
        return JsonPath.read(mvc.perform(postJson("/admin/llm/providers", body).cookie(admin)).andReturn().getResponse()
                .getContentAsString(), "$.provider.id");
    }

    private String key(String provider, String secret, boolean accepted) throws Exception {
        if (accepted) {
            a.acceptedKeys.add(secret);
            b.acceptedKeys.add(secret);
        }
        return JsonPath.read(mvc.perform(postJson("/admin/llm/providers/" + provider + "/keys",
                "{\"label\":\"" + secret + "\",\"secret\":\"" + secret + "\"}").cookie(admin)).andReturn().getResponse()
                .getContentAsString(), "$.id");
    }

    private void enable(String provider) throws Exception {
        mvc.perform(patch("/admin/llm/providers/" + provider).cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}")).andExpect(status().isOk());
    }

    private String route(String routeId, String provider, String upstream, String efforts, String recommended)
            throws Exception {
        String body = """
                {"routeId":"%s","displayName":"%s","providerId":"%s","upstreamModel":"%s","maxOutputTokens":1000,
                 "contextWindow":32000,"costInput":2000000,"costCachedInput":500000,"costOutput":6000000,
                 "allowedReasoningEfforts":%s,"recommendedReasoningEffort":%s,"extraParams":{"safe":true},"enabled":true}"""
                .formatted(routeId, routeId, provider, upstream, efforts, recommended);
        mvc.perform(postJson("/admin/llm/models", body).cookie(admin)).andExpect(status().isCreated());
        return routeId;
    }

    private String id(String routeId) {
        return jdbc.queryForObject("SELECT id::text FROM llm_model WHERE route_id = ?", String.class, routeId);
    }
}
