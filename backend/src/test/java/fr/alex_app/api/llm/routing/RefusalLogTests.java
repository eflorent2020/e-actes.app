package fr.alex_app.api.llm.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class RefusalLogTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String refusal(String body) {
        return FailoverExecutor.refusal(JSON, body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void theRefusedFieldIsLoggedNotTheClientsText() {
        String mistral = """
                {"object":"error","message":{"detail":[]},"detail":[{"type":"extra_forbidden","loc":["body","user"],
                "msg":"Extra inputs are not permitted","input":"secret text"}]}""";
        assertThat(refusal(mistral)).contains("extra_forbidden").contains("\"user\"")
                .contains("Extra inputs are not permitted").doesNotContain("secret text");
        assertThat(refusal("{\"error\":{\"code\":\"context_length_exceeded\",\"message\":\"Too long\"}}"))
                .isEqualTo("context_length_exceeded Too long");
        assertThat(refusal("""
                {"object":"error","message":"user: Extra inputs are not permitted","type":"invalid_request_invalid_args",
                "param":"user","code":"3051","raw_status_code":422}"""))
                .isEqualTo("3051 user: Extra inputs are not permitted (param user)");
        assertThat(refusal("{\"detail\":\"Invalid model\"}")).isEqualTo("Invalid model");
        assertThat(refusal("<html>")).isEqualTo("(not JSON)");
    }
}
