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
import java.util.Map;

/**
 * Lists the models an OpenAI-compatible server offers ({@code GET /v1/models}): OpenAI itself, OpenCode, AICredits and most gateways.
 * Plain Java on purpose: it is the same call whichever engine is selected, and it only runs when a model has just failed.
 */
public final class OpenAiModels {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final URI uri;
    private final String key;
    private final Map<String, String> headers;
    private final HttpClient http;
    private final Duration timeout;

    public OpenAiModels(String baseUrl, String key, Map<String, String> headers, Duration connect, Duration timeout) {
        String base = baseUrl == null || baseUrl.isBlank() ? "https://api.openai.com" : baseUrl.replaceAll("/+$", "");
        this.uri = URI.create(base + "/v1/models");
        this.key = key == null ? "" : key;
        this.headers = headers == null ? Map.of() : Map.copyOf(headers);
        this.http = HttpClient.newBuilder().connectTimeout(connect).version(HttpClient.Version.HTTP_1_1).build();
        this.timeout = timeout;
    }

    public List<String> list() {
        try {
            var rb = HttpRequest.newBuilder(uri).timeout(timeout).header("authorization", "Bearer " + key).GET();
            headers.forEach(rb::header);
            HttpResponse<String> r = http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() >= 300) throw new LlmHttpException(r.statusCode(), "model list answered HTTP " + r.statusCode(), null);
            List<String> ids = new ArrayList<>();
            JsonNode data = JSON.readTree(r.body()).path("data");
            for (JsonNode m : data) if (m.hasNonNull("id")) ids.add(m.get("id").asText());
            return ids;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmHttpException(0, "model list interrupted", e);
        } catch (IOException e) {
            throw new LlmHttpException(0, "model list failed: " + e.getClass().getSimpleName(), e);
        }
    }
}
