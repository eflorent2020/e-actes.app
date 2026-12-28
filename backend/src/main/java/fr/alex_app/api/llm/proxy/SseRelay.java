package fr.alex_app.api.llm.proxy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import fr.alex_app.api.llm.OpenAiErrors;
import fr.alex_app.api.llm.metering.Usage;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Relays a provider's SSE stream to the client event by event (CONCEPTION-model-router.md §11, §12): a keep-alive
 * comment while the provider is silent, the final `usage` chunk read and dropped unless the client asked for it,
 * the provider's silences bounded, the provider call dropped when the client goes away. Content is never kept: only
 * its length, for an estimate when the provider sends no usage.
 */
public final class SseRelay implements StreamingResponseBody {

    public enum End {
        COMPLETED, CLIENT_GONE, UPSTREAM_ERROR, UPSTREAM_TIMEOUT, SERVER_RESTARTING
    }

    /** How the stream ended: the usage if the provider sent it, otherwise how much text went through. */
    public record Result(End end, Usage usage, long contentChars, long firstByteMillis) {
    }

    private static final String EOF = "\u0000EOF";
    private static final String FAILED = "\u0000FAILED";

    private final InputStream upstream;
    private final boolean clientWantsUsage;
    private final Duration keepAlive;
    private final Duration firstByte;
    private final Duration idle;
    private final Instant deadline;
    private final JsonMapper json;
    private final Clock clock;
    private final Consumer<Result> onEnd;
    private final java.util.function.BooleanSupplier restarting;

    public SseRelay(InputStream upstream, boolean clientWantsUsage, Duration keepAlive, Duration firstByte,
            Duration idle, Instant deadline, JsonMapper json, Clock clock, Consumer<Result> onEnd) {
        this(upstream, clientWantsUsage, keepAlive, firstByte, idle, deadline, json, clock, onEnd, () -> false);
    }

    /** `restarting`: the server is shutting down, end the stream now with a last error event. */
    public SseRelay(InputStream upstream, boolean clientWantsUsage, Duration keepAlive, Duration firstByte,
            Duration idle, Instant deadline, JsonMapper json, Clock clock, Consumer<Result> onEnd,
            java.util.function.BooleanSupplier restarting) {
        this.restarting = restarting;
        this.upstream = upstream;
        this.clientWantsUsage = clientWantsUsage;
        this.keepAlive = keepAlive;
        this.firstByte = firstByte;
        this.idle = idle;
        this.deadline = deadline;
        this.json = json;
        this.clock = clock;
        this.onEnd = onEnd;
    }

    @Override
    public void writeTo(OutputStream out) {
        BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        Thread reader = Thread.ofVirtual().start(() -> read(lines));
        Instant start = clock.instant();
        Instant lastUpstream = start;
        boolean seenData = false;
        long firstByteMillis = -1;
        Usage usage = null;
        long chars = 0;
        End end = End.COMPLETED;
        try {
            while (true) {
                String line = lines.poll(keepAlive.toMillis(), TimeUnit.MILLISECONDS);
                Instant now = clock.instant();
                if (restarting.getAsBoolean()) {
                    end = End.SERVER_RESTARTING;
                    error(out, "server_restarting", "The server is restarting: send the request again.");
                    break;
                }
                if (line == null) {
                    Duration silence = Duration.between(lastUpstream, now);
                    if (silence.compareTo(seenData ? idle : firstByte) > 0 || now.isAfter(deadline)) {
                        end = End.UPSTREAM_TIMEOUT;
                        error(out, "upstream_timeout", "The model provider stopped answering.");
                        break;
                    }
                    write(out, ": keep-alive\n\n");
                    continue;
                }
                if (line == EOF) {
                    break;
                }
                if (line == FAILED) {
                    end = End.UPSTREAM_ERROR;
                    error(out, "upstream_error", "The model provider's stream broke.");
                    break;
                }
                lastUpstream = now;
                if (!line.startsWith("data:")) {
                    continue; // blank separators, comments, event names: we write our own framing
                }
                String payload = line.substring(5).strip();
                if (firstByteMillis < 0) {
                    firstByteMillis = Duration.between(start, now).toMillis();
                }
                seenData = true;
                if ("[DONE]".equals(payload)) {
                    write(out, "data: [DONE]\n\n");
                    continue;
                }
                JsonNode chunk = parse(payload);
                if (chunk != null) {
                    Usage u = Usage.of(chunk.get("usage"));
                    if (u != null) {
                        usage = u;
                    }
                    chars += contentChars(chunk);
                    if (u != null && chunk.path("choices").isEmpty() && !clientWantsUsage) {
                        continue; // the usage chunk the client did not ask for (some clients break on `choices: []`)
                    }
                }
                write(out, "data: " + payload + "\n\n");
            }
        } catch (IOException e) {
            end = End.CLIENT_GONE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            end = End.CLIENT_GONE;
        } finally {
            reader.interrupt();
            try {
                upstream.close();
            } catch (IOException ignored) {
                // the provider connection is dropped either way
            }
            onEnd.accept(new Result(end, usage, chars, Math.max(firstByteMillis, 0)));
        }
    }

    private void read(BlockingQueue<String> lines) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(upstream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                lines.put(line);
            }
            lines.put(EOF);
        } catch (IOException e) {
            lines.offer(FAILED);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private JsonNode parse(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Characters of text in a chunk (content and reasoning deltas). (pure, tested) */
    static long contentChars(JsonNode chunk) {
        long n = 0;
        for (JsonNode choice : chunk.path("choices")) {
            JsonNode delta = choice.path("delta");
            n += delta.path("content").asString("").length();
            n += delta.path("reasoning_content").asString("").length();
        }
        return n;
    }

    private void error(OutputStream out, String code, String message) throws IOException {
        write(out, "data: " + json.writeValueAsString(OpenAiErrors.body(code, "server_error", message, null)) + "\n\n");
    }

    private static void write(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }
}
