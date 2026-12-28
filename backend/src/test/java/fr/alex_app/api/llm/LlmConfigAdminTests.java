package fr.alex_app.api.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

/** CONCEPTION-model-router.md §5.4, §17 "API d'admin". */
class LlmConfigAdminTests extends IntegrationTest {

    static FakeProvider upstream;

    @BeforeAll
    static void start() throws Exception {
        upstream = new FakeProvider();
    }

    @AfterAll
    static void stop() {
        upstream.close();
    }

    private String providerJson(String code) {
        return """
                {"code":"%s","displayName":"Fake AI","legalEntity":"Fake SAS","country":"FR","region":"EU",
                 "baseUrl":"%s","priceCurrency":"EUR"}""".formatted(code, upstream.baseUrl());
    }

    private String createProvider(Cookie admin, String code) throws Exception {
        MvcResult r = mvc.perform(postJson("/admin/llm/providers", providerJson(code)).cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.provider.enabled").value(false)).andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.provider.id");
    }

    @Test
    void providerKeysAreWriteOnlyAndTestedAgainstTheProvider() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String code = "fake-" + UUID.randomUUID().toString().substring(0, 6);
        String provider = createProvider(admin, code);
        mvc.perform(postJson("/admin/llm/providers", providerJson(code)).cookie(admin))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_EXISTS"));
        // cannot be enabled without a key
        mvc.perform(patch("/admin/llm/providers/" + provider).cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROVIDER_HAS_NO_KEY"));

        String secret = "sk-test-" + UUID.randomUUID();
        upstream.acceptedKeys.add(secret);
        MvcResult key = mvc.perform(postJson("/admin/llm/providers/" + provider + "/keys",
                "{\"label\":\"principale\",\"secret\":\"" + secret + "\"}").cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.priority").value(1))
                .andExpect(jsonPath("$.secretLast4").value(secret.substring(secret.length() - 4)))
                .andExpect(jsonPath("$.secret").doesNotExist()).andReturn();
        String keyId = JsonPath.read(key.getResponse().getContentAsString(), "$.id");
        mvc.perform(postJson("/admin/llm/providers/" + provider + "/keys",
                "{\"label\":\"secours\",\"secret\":\"sk-wrong-key\"}").cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.priority").value(2));

        // the secret appears in no answer and in no audit line
        String keys = mvc.perform(get("/admin/llm/providers/" + provider + "/keys").cookie(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(keys).doesNotContain(secret).doesNotContain("sk-wrong-key");
        assertThat(jdbc.queryForObject("SELECT string_agg(detail::text, ' ') FROM admin_event", String.class))
                .doesNotContain(secret);

        // one route asks for a model the provider does not list
        mvc.perform(postJson("/admin/llm/models", modelJson("r-" + code, provider, "missing-model", 13000))
                .cookie(admin)).andExpect(status().isCreated());
        mvc.perform(postJson("/admin/llm/providers/" + provider + "/test", "{}").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].result.httpStatus").value(200))
                .andExpect(jsonPath("$[0].result.missingUpstreamModels[0]").value("missing-model"))
                .andExpect(jsonPath("$[1].result.httpStatus").value(401));
        mvc.perform(postJson("/admin/llm/providers/" + provider + "/keys/" + keyId + "/test", "{}").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.upstreamModelCount").value(2));

        mvc.perform(patch("/admin/llm/providers/" + provider).cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activeKeys").value(2));
        // the provider is used by a route: not deletable
        mvc.perform(delete("/admin/llm/providers/" + provider).cookie(admin).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IN_USE"));
    }

    @Test
    void routesAreValidatedOrderedAndPriced() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        String code = "price-" + UUID.randomUUID().toString().substring(0, 6);
        String provider = createProvider(admin, code);
        mvc.perform(postJson("/admin/llm/models", modelJson("bad", provider, "x", 9000)).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].code").value("BELOW_COST"));
        mvc.perform(postJson("/admin/llm/models", """
                {"routeId":"r-eff-%s","displayName":"X","providerId":"%s","upstreamModel":"x","maxOutputTokens":10,
                 "contextWindow":100,"costInput":1,"costCachedInput":1,"costOutput":1,
                 "allowedReasoningEfforts":["low","medium"],"recommendedReasoningEffort":"high"}""".formatted(code, provider))
                .cookie(admin)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("recommendedReasoningEffort"));
        mvc.perform(postJson("/admin/llm/models", """
                {"routeId":"r-x-%s","displayName":"X","providerId":"%s","upstreamModel":"x","maxOutputTokens":10,
                 "contextWindow":100,"costInput":1,"costCachedInput":1,"costOutput":1,"extraParams":{"model":"y"}}"""
                .formatted(code, provider)).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].code").value("RESERVED"));

        String a = id(mvc.perform(postJson("/admin/llm/models", modelJson("a-" + code, provider, "fake-large", 13000))
                .cookie(admin)).andExpect(status().isCreated()).andExpect(jsonPath("$.model.marginBp").value(13000))
                .andExpect(jsonPath("$.customerEurPerMtok.input").value(2.6)).andReturn());
        String b = id(mvc.perform(postJson("/admin/llm/models", modelJson("b-" + code, provider, "fake-small", 15000))
                .cookie(admin)).andExpect(status().isCreated()).andReturn());

        // b becomes the default (rank 1), every other route slides
        MvcResult reordered = mvc.perform(put("/admin/llm/models/" + b + "/default").cookie(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].model.id").value(b)).andReturn();
        List<String> ids = JsonPath.read(reordered.getResponse().getContentAsString(), "$[*].model.id");
        assertThat(ids).contains(a);
        mvc.perform(put("/admin/llm/models/priorities").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"order\":[\"" + a + "\"]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].code").value("INCOMPLETE"));

        // a plan whose factor would sell below cost is refused; a fair one is priced
        mvc.perform(postJson("/admin/llm/plans", planJson("loss-" + code, 5000)).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].code").value("BELOW_COST"));
        mvc.perform(postJson("/admin/llm/plans", planJson("p-" + code, 9000)).cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.alertThresholds[1]").value(100));
        mvc.perform(get("/admin/llm/models/" + a + "/price-preview").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.customerEurPerMtok.output").value(7.8))
                .andExpect(jsonPath("$.byPlan[?(@.plan == 'p-" + code + "')].customerEurPerMtok.input").value(2.34));

        // bulk margin: sensitive (needs a fresh code)
        jdbc.update("UPDATE user_session SET mfa_step_up_at = now() - interval '6 minutes'");
        mvc.perform(patch("/admin/llm/models/margin").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"marginBp\":12000,\"providerId\":\"" + provider + "\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("STEP_UP_REQUIRED"));
    }

    @Test
    void usdPricesFollowTheExchangeRateAndSettingsAreBounded() throws Exception {
        Cookie admin = adminSession(uniqueEmail());
        mvc.perform(postJson("/admin/llm/fx-rates", "{\"currency\":\"USD\",\"eurPerUnitMicro\":920000}").cookie(admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].currency").value("USD"));
        mvc.perform(get("/admin/settings").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.key == 'llm.failover.max-attempts')].value").value(3));
        mvc.perform(patch("/admin/settings").cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"llm.failover.max-attempts\":9,\"nope\":1}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.length()").value(2));
        mvc.perform(patch("/admin/settings").cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"llm.failover.max-attempts\":2,\"llm.sse-keepalive\":\"PT20S\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.key == 'llm.failover.max-attempts')].value").value(2))
                .andExpect(jsonPath("$[?(@.key == 'llm.sse-keepalive')].value").value("PT20S"));
        mvc.perform(patch("/admin/settings").cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"llm.failover.max-attempts\":null,\"llm.sse-keepalive\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.key == 'llm.failover.max-attempts')].value").value(3));
    }

    @Test
    void everyRouteIsForAdminsWithTheirSecondFactor() throws Exception {
        Cookie user = registeredUser(uniqueEmail(), "USER", "CUSTOMER");
        Cookie unenrolled = registeredUser(uniqueEmail(), "USER", "ADMIN");
        for (String path : List.of("/admin/llm/providers", "/admin/llm/models", "/admin/llm/plans",
                "/admin/llm/fx-rates", "/admin/settings")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).cookie(user)).andExpect(status().isForbidden());
            mvc.perform(get(path).cookie(unenrolled)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("MFA_ENROLLMENT_REQUIRED"));
        }
        Cookie admin = adminSession(uniqueEmail());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/admin/llm/plans")
                .cookie(admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_FAILED"));
    }

    private static String modelJson(String route, String provider, String upstream, int margin) {
        return """
                {"routeId":"%s","displayName":"Route %s","providerId":"%s","upstreamModel":"%s",
                 "maxOutputTokens":1000,"contextWindow":32000,"costInput":2000000,"costCachedInput":500000,
                 "costOutput":6000000,"marginBp":%d}""".formatted(route, route, provider, upstream, margin);
    }

    private static String planJson(String code, int factor) {
        return """
                {"code":"%s","displayName":"Plan","monthlyBudgetMicroEur":20000000,"priceFactorBp":%d}"""
                .formatted(code, factor);
    }

    private static String id(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$.model.id");
    }
}
