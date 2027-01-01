package fr.alex_app.api.llm.proxy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import fr.alex_app.api.llm.OpenAiErrors;
import fr.alex_app.api.llm.OpenAiErrors.OpenAiException;
import fr.alex_app.api.llm.config.LlmConfig.Model;

/**
 * The client's Chat Completions body, rewritten for one route (CONCEPTION-model-router.md §4.3): whitelist, output
 * cap, reasoning effort (the client's choice among the route's, else the recommended one), usage always asked in
 * streaming, pseudonymous `user`, the route's forced parameters last. The provider's dialect adapts what its API
 * refuses: Mistral rejects unknown fields (422 "Extra inputs are not permitted"), so it gets neither `user` nor
 * `stream_options` (it sends the usage in the last chunk anyway), `max_tokens` and `random_seed`.
 */
public final class RequestSanitizer {

    private static final Set<String> PASSED = Set.of("messages", "tools", "tool_choice", "response_format",
            "temperature", "top_p", "stop", "seed", "parallel_tool_calls", "frequency_penalty", "presence_penalty");

    /** The provider dialects (`llm_provider.dialect`). */
    public static final String OPENAI = "OPENAI";
    public static final String MISTRAL = "MISTRAL";
    public static final Set<String> DIALECTS = Set.of(OPENAI, MISTRAL);

    /** The client's intent, read once. */
    public record ClientRequest(Map<String, Object> body, String model, boolean stream, boolean wantsUsage,
            String reasoningEffort, Long maxTokens, String maxTokensField) {
    }

    /** What goes to one route, and what was applied. */
    public record Upstream(Map<String, Object> body, String reasoningEffort, long maxOutputTokens) {
    }

    private RequestSanitizer() {
    }

    @SuppressWarnings("unchecked")
    public static ClientRequest read(Map<String, Object> body) {
        if (body == null) {
            throw OpenAiErrors.invalidRequest("A JSON body is required.");
        }
        Object messages = body.get("messages");
        if (!(messages instanceof List<?> list) || list.isEmpty()) {
            throw OpenAiErrors.invalidRequest("`messages` must be a non-empty array.");
        }
        Object n = body.get("n");
        if (n != null && !(n instanceof Number num && num.intValue() == 1)) {
            throw OpenAiErrors.invalidRequest("`n` other than 1 is not supported.");
        }
        Object model = body.get("model");
        if (model != null && !(model instanceof String)) {
            throw OpenAiErrors.invalidRequest("`model` must be a string.");
        }
        boolean stream = Boolean.TRUE.equals(body.get("stream"));
        boolean wantsUsage = body.get("stream_options") instanceof Map<?, ?> so
                && Boolean.TRUE.equals(((Map<String, Object>) so).get("include_usage"));
        Object effort = body.get("reasoning_effort");
        if (effort != null && !(effort instanceof String)) {
            throw OpenAiErrors.invalidRequest("`reasoning_effort` must be a string.");
        }
        String field = body.containsKey("max_completion_tokens") ? "max_completion_tokens" : "max_tokens";
        Object max = body.get(field);
        if (max != null && !(max instanceof Number m && m.longValue() > 0)) {
            throw OpenAiErrors.invalidRequest("`" + field + "` must be a positive integer.");
        }
        return new ClientRequest(body, (String) model, stream, wantsUsage, (String) effort,
                max == null ? null : ((Number) max).longValue(), field);
    }

    /**
     * The body for one route. `strict`: the requested route refuses an effort it does not allow (400); a failover
     * route quietly uses its recommended effort instead.
     */
    public static Upstream forRoute(ClientRequest c, Model m, String dialect, UUID userId, boolean strict) {
        boolean mistral = MISTRAL.equals(dialect);
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : c.body().entrySet()) {
            if (PASSED.contains(e.getKey())) {
                out.put(mistral && e.getKey().equals("seed") ? "random_seed" : e.getKey(), e.getValue());
            }
        }
        out.put("model", m.upstreamModel());
        long max = c.maxTokens() == null ? m.maxOutputTokens() : Math.min(c.maxTokens(), m.maxOutputTokens());
        out.put(mistral ? "max_tokens" : c.maxTokensField(), max);
        String effort = effort(c.reasoningEffort(), m, strict);
        if (effort != null) {
            out.put("reasoning_effort", effort);
        }
        out.put("stream", c.stream());
        if (!mistral) {
            if (c.stream()) {
                out.put("stream_options", Map.of("include_usage", true));
            }
            out.put("user", pseudonym(userId));
        }
        out.putAll(m.extraParams());
        return new Upstream(out, effort, max);
    }

    /** The effort applied on a route. (pure, tested) */
    static String effort(String asked, Model m, boolean strict) {
        if (m.allowedReasoningEfforts().isEmpty()) {
            return null;
        }
        if (asked == null) {
            return m.recommendedReasoningEffort();
        }
        if (m.allowedReasoningEfforts().contains(asked)) {
            return asked;
        }
        if (strict) {
            throw new OpenAiException(org.springframework.http.HttpStatus.BAD_REQUEST, "invalid_reasoning_effort",
                    "invalid_request_error", "`reasoning_effort` must be one of " + m.allowedReasoningEfforts() + ".",
                    false, null);
        }
        return m.recommendedReasoningEffort();
    }

    /** A stable pseudonym of the account: the provider never sees the email nor the id. */
    static String pseudonym(UUID userId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(("alex-llm-user:" + userId).getBytes(StandardCharsets.US_ASCII));
            return "u_" + HexFormat.of().formatHex(hash, 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A pessimistic estimate of the input tokens (the reservation and the context check): bytes / 3. */
    public static long estimateInputTokens(byte[] rawBody) {
        return (rawBody.length + 2) / 3;
    }
}
