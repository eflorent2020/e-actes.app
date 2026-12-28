package fr.alex_app.api.llm.proxy;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import org.springframework.stereotype.Component;

import fr.alex_app.api.llm.config.LlmConfig.Provider;

/**
 * One call to a provider's `/chat/completions` (java.net.http, virtual threads): the answer's status and headers
 * within the provider's delay (headers for a stream, the whole answer otherwise), the body as a stream. Nothing of
 * the client's request is forwarded but the body built for the route.
 */
@Component
public class UpstreamClient {

    public enum Failure {
        CONNECT, TIMEOUT
    }

    /** The provider could not be reached or did not answer in time. */
    public static class UpstreamUnreachable extends Exception {
        private final Failure failure;

        UpstreamUnreachable(Failure failure, Throwable cause) {
            super(failure.name(), cause);
            this.failure = failure;
        }

        public Failure failure() {
            return failure;
        }
    }

    public record Opened(int status, String contentType, InputStream body) {
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public Opened open(Provider provider, String apiKey, byte[] body, boolean stream) throws UpstreamUnreachable {
        Duration wait = Duration.ofSeconds(stream ? provider.timeoutHeadersSeconds() : provider.timeoutFirstByteSeconds());
        HttpRequest request = HttpRequest.newBuilder(URI.create(base(provider.baseUrl()) + "/chat/completions"))
                .timeout(wait).header("Authorization", "Bearer " + apiKey).header("Content-Type", "application/json")
                .header("Accept", stream ? "text/event-stream" : "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        try {
            HttpResponse<InputStream> r = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            return new Opened(r.statusCode(), r.headers().firstValue("Content-Type").orElse(""), r.body());
        } catch (HttpTimeoutException e) {
            throw new UpstreamUnreachable(Failure.TIMEOUT, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpstreamUnreachable(Failure.CONNECT, e);
        } catch (IOException | IllegalArgumentException e) {
            throw new UpstreamUnreachable(Failure.CONNECT, e);
        }
    }

    static String base(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** Reads and closes a body we will not relay (a failed attempt). */
    static void discard(InputStream body) {
        try (body) {
            body.readNBytes(64 * 1024);
        } catch (IOException ignored) {
            // nothing to do
        }
    }
}
