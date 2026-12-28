package fr.alex_app.api.llm.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * `GET {base_url}/models` with one key (admin test, §5.4): is the provider reachable, does it accept the key, does
 * it list the models the routes ask for. Never returns the key nor the provider's raw answer.
 */
@Component
public class ProviderProbe {

    public record Result(boolean ok, int httpStatus, long latencyMs, int upstreamModelCount,
            List<String> missingUpstreamModels, String error) {
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final JsonMapper json;

    public ProviderProbe(JsonMapper json) {
        this.json = json;
    }

    public Result probe(String baseUrl, String apiKey, Set<String> expectedModels) {
        long start = System.nanoTime();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(trimSlash(baseUrl) + "/models"))
                    .timeout(Duration.ofSeconds(15)).header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json").GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            long latency = (System.nanoTime() - start) / 1_000_000;
            if (response.statusCode() / 100 != 2) {
                return new Result(false, response.statusCode(), latency, 0, List.of(), "HTTP_" + response.statusCode());
            }
            Set<String> listed = listedModels(response.body());
            List<String> missing = new ArrayList<>(new TreeSet<>(expectedModels));
            missing.removeAll(listed);
            return new Result(missing.isEmpty(), response.statusCode(), latency, listed.size(), missing,
                    missing.isEmpty() ? null : "MISSING_MODELS");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(false, 0, (System.nanoTime() - start) / 1_000_000, 0, List.of(), "INTERRUPTED");
        } catch (Exception e) {
            return new Result(false, 0, (System.nanoTime() - start) / 1_000_000, 0, List.of(),
                    "UNREACHABLE: " + e.getClass().getSimpleName());
        }
    }

    private Set<String> listedModels(String body) {
        Set<String> ids = new TreeSet<>();
        JsonNode data = json.readTree(body).path("data");
        for (JsonNode m : data) {
            if (m.path("id").isString()) {
                ids.add(m.path("id").asString());
            }
        }
        return ids;
    }

    static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
