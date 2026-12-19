package com.aiengineering.structured_output.infrastructure;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.infrastructure.nativeoutput.NativeStructuredLlm;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The native adapter with a fake {@code LlmChat}: what it asks the provider for, and what it does with each way a reply can end. No key, no network. */
class NativeStructuredLlmTest {
    final List<ChatRequest> sent = new ArrayList<>();

    private NativeStructuredLlm replying(String text, String finishReason) {
        LlmChat fake = request -> {
            sent.add(request);
            return new ChatOutcome(text, 120L, 30L, finishReason);
        };
        return new NativeStructuredLlm(fake);
    }

    @Test
    void itAsksTheProviderToEnforceTheStrictSchemaAndKeepsTheSchemaOutOfThePrompt() {
        var out = replying("{\"vendor\":\"ACME\",\"invoiceNumber\":\"INV-1\",\"total\":50.5,\"currency\":null,\"lineItems\":[\"x\"]}", "end_turn")
                .one("Extract invoice fields.", "Invoice from ACME", InvoiceData.class);

        assertThat(out.value()).isEqualTo(new InvoiceData("ACME", "INV-1", new BigDecimal("50.5"), null, List.of("x")));
        assertThat(out.usage().inputTokens()).isEqualTo(120);
        ChatRequest req = sent.get(0);
        assertThat(req.jsonSchema()).contains("\"additionalProperties\":false").contains("\"required\":[\"vendor\"");
        assertThat(req.system()).isEqualTo("Extract invoice fields.");                       // no "reply with ONLY JSON ... schema:" text
        assertThat(req.messages()).hasSize(1);
        assertThat(req.messages().get(0).content()).isEqualTo("Invoice from ACME");
    }

    @Test
    void aListTravelsInsideAnItemsObject() {
        var out = replying("{\"items\":[{\"owner\":\"Ann\",\"task\":\"send it\",\"due\":null}]}", "end_turn").many("x", "notes", ActionItem.class);
        assertThat(out.value()).containsExactly(new ActionItem("Ann", "send it", null));
        assertThat(sent.get(0).jsonSchema()).startsWith("{\"type\":\"object\",\"properties\":{\"items\"");
        assertThat(replying("{\"items\":[]}", "end_turn").many("x", "no actions here", ActionItem.class).value()).isEmpty();
    }

    @Test
    void aRefusalOrACutOffReplyIsNotParsedEvenIfItLooksLikeJson() {
        // The docs: parse only when the stop reason is end_turn. A cut-off reply can be a valid prefix or a different shape.
        assertThatThrownBy(() -> replying("{\"category\":\"BILLING\"}", "max_tokens").one("x", "y", Triage.class))
                .isInstanceOf(UnparseableOutput.class).hasMessageContaining("max_tokens").hasMessageContaining("token limit");
        assertThatThrownBy(() -> replying("I can't help with that.", "refusal").one("x", "y", Triage.class))
                .isInstanceOf(UnparseableOutput.class).hasMessageContaining("refusal").hasMessageContaining("declined");
        assertThatThrownBy(() -> replying("{}", "model_context_window_exceeded").one("x", "y", Triage.class)).isInstanceOf(UnparseableOutput.class);
    }

    @Test
    void anEmptyReplyIsReportedAsPossiblyDeclined() {
        assertThatThrownBy(() -> replying("", "end_turn").one("x", "y", Triage.class))
                .isInstanceOf(UnparseableOutput.class).hasMessageContaining("no text").hasMessageContaining("declined");
    }

    @Test
    void otherStopReasonsAndAMissingOneAreTreatedAsComplete() {
        // Spring AI reports "stop", other engines "end_turn"; an absent reason must not block a good reply.
        String json = "{\"category\":\"BILLING\",\"priority\":\"HIGH\",\"summary\":\"s\"}";
        assertThat(replying(json, "stop").one("x", "y", Triage.class).value().summary()).isEqualTo("s");
        assertThat(replying(json, null).one("x", "y", Triage.class).value().summary()).isEqualTo("s");
    }

    @Test
    void enumCapitalisationIsToleratedButAnUnknownValueStillFailsLoudly() {
        // The docs warn that an enum can come back with different capitalisation: that is read, not rejected.
        var ok = replying("{\"category\":\"billing\",\"priority\":\"High\",\"summary\":\"s\"}", "end_turn").one("x", "y", Triage.class);
        assertThat(ok.value().category()).isEqualTo(com.aiengineering.structured_output.domain.model.Category.BILLING);
        assertThatThrownBy(() -> replying("{\"category\":\"refunds\",\"priority\":\"HIGH\",\"summary\":\"s\"}", "end_turn").one("x", "y", Triage.class))
                .isInstanceOf(UnparseableOutput.class);
    }
}
