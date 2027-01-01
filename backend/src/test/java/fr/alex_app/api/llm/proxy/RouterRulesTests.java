package fr.alex_app.api.llm.proxy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;
import fr.alex_app.api.llm.config.LlmConfig.Model;
import tools.jackson.databind.json.JsonMapper;

class RouterRulesTests {

    private static Model route(List<String> efforts, String recommended) {
        return new Model(UUID.randomUUID(), "r", "R", null, UUID.randomUUID(), "up", recommended, efforts, 100, 1000,
                Map.of("safe", true), 1, 1, 1, 13000, 0, List.of(), 1, true, true, Instant.now(), Instant.now());
    }

    @Test
    void reasoningEffortFollowsTheRoute() {
        Model r = route(List.of("low", "medium"), "medium");
        assertThat(RequestSanitizer.effort(null, r, true)).isEqualTo("medium");
        assertThat(RequestSanitizer.effort("low", r, true)).isEqualTo("low");
        assertThatThrownBy(() -> RequestSanitizer.effort("high", r, true)).isInstanceOf(OpenAiException.class);
        assertThat(RequestSanitizer.effort("high", r, false)).isEqualTo("medium"); // failover route: its own choice
        assertThat(RequestSanitizer.effort("high", route(List.of(), null), true)).isNull();
    }

    @Test
    void theBodyIsRewrittenForTheRoute() {
        Map<String, Object> body = Map.of("model", "auto", "messages", List.of(Map.of("role", "user", "content", "x")),
                "max_completion_tokens", 5000, "stream", true, "logprobs", true, "extra", 1);
        var c = RequestSanitizer.read(body);
        assertThat(c.stream()).isTrue();
        assertThat(c.wantsUsage()).isFalse();
        var up = RequestSanitizer.forRoute(c, route(List.of("low"), "low"), RequestSanitizer.OPENAI,
                UUID.randomUUID(), true);
        assertThat(up.body()).containsEntry("model", "up").containsEntry("max_completion_tokens", 100L)
                .containsEntry("stream_options", Map.of("include_usage", true)).containsEntry("safe", true)
                .doesNotContainKeys("logprobs", "extra", "max_tokens").containsKey("user");
        assertThat(RequestSanitizer.pseudonym(UUID.fromString("00000000-0000-0000-0000-000000000001")))
                .matches("u_[0-9a-f]{24}");
        assertThatThrownBy(() -> RequestSanitizer.read(Map.of("messages", List.of(), "model", "x")))
                .isInstanceOf(OpenAiException.class);
        assertThatThrownBy(() -> RequestSanitizer.read(Map.of("messages", List.of(Map.of()), "max_tokens", -1)))
                .isInstanceOf(OpenAiException.class);
    }

    @Test
    void mistralGetsOnlyTheFieldsItAccepts() {
        Map<String, Object> body = Map.of("messages", List.of(Map.of("role", "user", "content", "x")),
                "max_completion_tokens", 5000, "stream", true, "seed", 7, "temperature", 0.2);
        var up = RequestSanitizer.forRoute(RequestSanitizer.read(body), route(List.of("low"), "low"),
                RequestSanitizer.MISTRAL, UUID.randomUUID(), true);
        assertThat(up.body()).containsEntry("max_tokens", 100L).containsEntry("random_seed", 7)
                .containsEntry("temperature", 0.2).containsEntry("stream", true)
                .doesNotContainKeys("user", "stream_options", "seed", "max_completion_tokens");
    }

    @Test
    void streamTextIsCountedNotKept() {
        JsonMapper json = JsonMapper.builder().build();
        assertThat(SseRelay.contentChars(json.readTree(
                "{\"choices\":[{\"delta\":{\"content\":\"abc\",\"reasoning_content\":\"de\"}},{\"delta\":{}}]}")))
                .isEqualTo(5);
        assertThat(ChatService.estimate(30, 9).completion()).isEqualTo(3);
        assertThat(fr.alex_app.api.llm.routing.KeySelectorAccess.rotate(List.of(1, 2, 3), 1)).containsExactly(2, 3, 1);
    }
}
