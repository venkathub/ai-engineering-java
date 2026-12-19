package com.aiengineering.sdkllm;

import com.aiengineering.plainllm.Spans;
import com.anthropic.core.RequestOptions;
import com.anthropic.core.http.Headers;
import com.anthropic.core.http.HttpClient;
import com.anthropic.core.http.HttpRequest;
import com.anthropic.core.http.HttpResponse;
import com.anthropic.errors.AnthropicIoException;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient.Version;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The SDK's HTTP layer, implemented on the JDK {@code HttpClient}.
 * <ul>
 *   <li><b>What</b>: the SDK builds the request (URL, headers, JSON body) and parses the response; this class only moves bytes.</li>
 *   <li><b>Why here</b>: the SDK normally ships an OkHttp transport as a separate artifact. It is not in the offline Maven cache, and writing
 *       ~60 lines shows exactly where the SDK ends and the network begins.</li>
 *   <li><b>Resilience</b>: not done here. The SDK wraps this transport with its own retries (429, 5xx, network errors), which the plain engine hand-wrote.</li>
 *   <li><b>Tracing</b>: each exchange is an {@code http.client.requests} span that ends when the headers arrive, so the journal can split a call
 *       into prepare / network / finish. The key travels in a header and is never logged.</li>
 * </ul>
 */
final class JdkSdkTransport implements HttpClient {
    /** Headers the JDK client sets itself and refuses to accept from callers. */
    private static final Set<String> RESTRICTED = Set.of("connection", "content-length", "expect", "host", "upgrade");

    private final java.net.http.HttpClient http;
    private final Duration readTimeout;
    private final ObservationRegistry registry;

    JdkSdkTransport(Duration connectTimeout, Duration readTimeout, ObservationRegistry registry) {
        this.http = java.net.http.HttpClient.newBuilder().connectTimeout(connectTimeout).version(Version.HTTP_1_1).build();
        this.readTimeout = readTimeout;
        this.registry = registry == null ? ObservationRegistry.NOOP : registry;
    }

    @Override
    public HttpResponse execute(HttpRequest request, RequestOptions options) {
        URI uri = URI.create(request.url());
        var builder = java.net.http.HttpRequest.newBuilder(uri).timeout(options.timeout().map(t -> t.request()).orElse(readTimeout));
        Headers headers = request.headers();
        for (String name : headers.names()) {
            if (RESTRICTED.contains(name.toLowerCase())) continue;
            for (String v : headers.values(name)) builder.header(name, v);
        }
        byte[] body = new byte[0];
        if (request.body().isPresent()) {
            try (var rb = request.body().get()) {
                var out = new ByteArrayOutputStream();
                rb.writeTo(out);
                body = out.toByteArray();
                if (rb.contentType() != null) builder.header("content-type", rb.contentType());
            }
        }
        boolean hasBody = body.length > 0 || "POST".equals(request.method().name());
        builder.method(request.method().name(), hasBody ? BodyPublishers.ofByteArray(body) : BodyPublishers.noBody());

        Observation span = Spans.http(registry, uri.getHost(), request.method().name(), uri.getPath());
        try {
            var res = http.send(builder.build(), BodyHandlers.ofInputStream());
            Spans.httpDone(span, res.statusCode());
            span.stop();
            Headers.Builder hb = Headers.builder();
            res.headers().map().forEach(hb::put);
            return new Response(res.statusCode(), hb.build(), res.body());
        } catch (IOException e) {
            span.error(e);
            span.stop();
            throw new AnthropicIoException("HTTP request failed: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            span.stop();
            Thread.currentThread().interrupt();
            throw new AnthropicIoException("interrupted", e);
        }
    }

    @Override
    public CompletableFuture<HttpResponse> executeAsync(HttpRequest request, RequestOptions options) {
        return CompletableFuture.supplyAsync(() -> execute(request, options));
    }

    @Override
    public void close() {
        // the JDK client holds no resources that need an explicit close
    }

    private record Response(int statusCode, Headers headers, InputStream body) implements HttpResponse {
        @Override
        public void close() {
            try {
                body.close();
            } catch (IOException ignore) {
                // nothing useful to do while closing
            }
        }
    }
}
