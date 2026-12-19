package com.aiengineering.structured_output.infrastructure;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.StreamEvent;
import com.aiengineering.structured_output.infrastructure.nativeoutput.NativeStructuredStream;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The streaming adapter with a fake model stream: pieces are forwarded as they come, and the text is parsed only after the stream ended. */
class NativeStructuredStreamTest {
    final List<ChatRequest> sent = new ArrayList<>();

    private NativeStructuredStream streaming(Flux<StreamChunk> chunks) {
        LlmChat fake = new LlmChat() {
            @Override public ChatOutcome complete(ChatRequest r) { throw new AssertionError("a stream must not call complete"); }
            @Override public Flux<StreamChunk> stream(ChatRequest r) { sent.add(r); return chunks; }
        };
        return new NativeStructuredStream(fake);
    }

    private static Flux<StreamChunk> chunks(String stop, String... pieces) {
        List<StreamChunk> list = new ArrayList<>();
        for (String p : pieces) list.add(new StreamChunk.Text(p));
        list.add(new StreamChunk.Usage(500, 40));
        if (stop != null) list.add(new StreamChunk.Stop(stop));
        return Flux.fromIterable(list);
    }

    @Test
    void piecesAreForwardedAsDeltasThenOneParsedValueWithTheTokens() {
        var events = streaming(chunks("end_turn", "{\"vendor\":\"ACME\",\"invoiceNumber\":\"INV-1\",", "\"total\":50.5,\"currency\":\"USD\",\"lineItems\":[]}"))
                .stream("sys", "text", InvoiceData.class, false).collectList().block();

        assertThat(events).hasSize(3);
        assertThat(events.get(0)).isEqualTo(new StreamEvent.Delta("{\"vendor\":\"ACME\",\"invoiceNumber\":\"INV-1\","));
        assertThat(events.get(1)).isInstanceOf(StreamEvent.Delta.class);
        var parsed = (StreamEvent.Parsed) events.get(2);
        assertThat(parsed.value()).isEqualTo(new InvoiceData("ACME", "INV-1", new BigDecimal("50.5"), "USD", List.of()));
        assertThat(parsed.usage().inputTokens()).isEqualTo(500);
        assertThat(sent.get(0).jsonSchema()).contains("\"additionalProperties\":false");           // the schema is a request field, as in the blocking native mode
        assertThat(sent.get(0).system()).isEqualTo("sys");
    }

    @Test
    void aListStreamsAsAnItemsObjectAndParsesToAList() {
        var events = streaming(chunks("end_turn", "{\"items\":[{\"owner\":\"Ann\",\"task\":\"x\",\"due\":null}", "]}"))
                .stream("s", "u", ActionItem.class, true).collectList().block();
        assertThat(((StreamEvent.Parsed) events.get(events.size() - 1)).value()).isEqualTo(List.of(new ActionItem("Ann", "x", null)));
        assertThat(sent.get(0).jsonSchema()).startsWith("{\"type\":\"object\",\"properties\":{\"items\"");
    }

    @Test
    void nothingIsParsedBeforeTheStreamEndsAndACutOffReplyIsAProblem() {
        // the text looks like finished JSON, but the stop reason says it was cut at the token limit: it must not be trusted
        var events = streaming(chunks("max_tokens", "{\"vendor\":\"ACME\"}")).stream("s", "u", InvoiceData.class, false).collectList().block();
        assertThat(events.get(events.size() - 1)).isInstanceOfSatisfying(StreamEvent.Problem.class, p -> assertThat(p.message()).contains("max_tokens").contains("token limit"));
        assertThat(events).noneMatch(e -> e instanceof StreamEvent.Parsed);
    }

    @Test
    void aRefusalAnEmptyReplyAndBrokenJsonAreEachAProblem() {
        var refused = streaming(chunks("refusal", "I cannot help")).stream("s", "u", InvoiceData.class, false).collectList().block();
        assertThat(((StreamEvent.Problem) refused.get(refused.size() - 1)).message()).contains("refusal").contains("declined");
        var empty = streaming(chunks("end_turn")).stream("s", "u", InvoiceData.class, false).collectList().block();
        assertThat(((StreamEvent.Problem) empty.get(0)).message()).contains("no text");
        var broken = streaming(chunks("end_turn", "{\"vendor\":")).stream("s", "u", InvoiceData.class, false).collectList().block();
        assertThat(((StreamEvent.Problem) broken.get(broken.size() - 1)).message()).contains("did not parse");
    }

    @Test
    void anUpstreamFailureBecomesAMaskedProblemNotAnErrorSignal() {
        Flux<StreamChunk> failing = Flux.concat(Flux.just(new StreamChunk.Text("{")), Flux.error(new IllegalStateException("upstream said key sk-secret123 is bad")));
        var events = streaming(failing).stream("s", "u", InvoiceData.class, false).collectList().block();
        var last = (StreamEvent.Problem) events.get(events.size() - 1);
        assertThat(last.message()).doesNotContain("sk-secret123").contains("server log");
    }
}
