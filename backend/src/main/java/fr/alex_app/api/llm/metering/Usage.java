package fr.alex_app.api.llm.metering;

import tools.jackson.databind.JsonNode;

/**
 * Tokens as the provider reports them (OpenAI `usage`): `cached` is part of `prompt`, `reasoning` part of
 * `completion` (CONCEPTION-model-router.md §7.1).
 */
public record Usage(long prompt, long cached, long completion, long reasoning) {

    public static final Usage NONE = new Usage(0, 0, 0, 0);

    /** From a `usage` object; null when absent or not an object. */
    public static Usage of(JsonNode usage) {
        if (usage == null || !usage.isObject()) {
            return null;
        }
        return new Usage(usage.path("prompt_tokens").asLong(0),
                usage.path("prompt_tokens_details").path("cached_tokens").asLong(0),
                usage.path("completion_tokens").asLong(0),
                usage.path("completion_tokens_details").path("reasoning_tokens").asLong(0));
    }
}
