package com.aiengineering.plainllm.model;

import com.aiengineering.plainllm.LlmHttpException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Lists the models Anthropic offers ({@code GET /v1/models?limit=100}). Plain Java on purpose: the same call whichever engine is selected,
 * and it only runs when a model has just failed.
 */
public final class AnthropicModels {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final URI uri;
    private final String key;
    private final HttpClient http;
    private final Duration timeout;

    public AnthropicModels(String baseUrl, String key, Duration connect, Duration timeout) {
        String base = baseUrl == null || baseUrl.isBlank() ? "https://api.anthropic.com" : baseUrl.replaceAll("/+$", "");
        this.uri = URI.create(base + "/v1/models?limit=100");
        this.key = key == null ? "" : key;
        this.http = HttpClient.newBuilder().connectTimeout(connect).version(HttpClient.Version.HTTP_1_1).build();
        this.timeout = timeout;
    }

    public List<String> list() {
        try {
            var req = HttpRequest.newBuilder(uri).timeout(timeout).header("x-api-key", key).header("anthropic-version", "2023-06-01").GET().build();
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() >= 300) throw new LlmHttpException(r.statusCode(), "model list answered HTTP " + r.statusCode(), null);
            List<String> ids = new ArrayList<>();
            for (JsonNode m : JSON.readTree(r.body()).path("data")) if (m.hasNonNull("id")) ids.add(m.get("id").asText());
            return ids;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmHttpException(0, "model list interrupted", e);
        } catch (IOException e) {
            throw new LlmHttpException(0, "model list failed: " + e.getClass().getSimpleName(), e);
        }
    }
}
