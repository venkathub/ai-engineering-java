package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.Category;
import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Priority;
import com.aiengineering.structured_output.domain.model.StructuredMode;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.JsonCodec;
import com.aiengineering.structured_output.domain.port.SchemaProvider;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Every use case, including the retry loop, with plain Java fakes: no Spring, no key, no network. */
class ServicesWithFakePortsTest {

    /** Scripted model: each call pops the next reply (a value, or an exception to throw). Records the user messages it received. */
    static class ScriptedLlm implements StructuredLlm {
        final List<String> users = new ArrayList<>();
        final List<Supplier<Object>> script = new ArrayList<>();
        String lastSystem;

        ScriptedLlm then(Object value) { script.add(() -> value); return this; }
        ScriptedLlm thenThrow(RuntimeException e) { script.add(() -> { throw e; }); return this; }

        @SuppressWarnings("unchecked")
        private <R> Extracted<R> next(String system, String user) {
            lastSystem = system;
            users.add(user);
            Object v = script.remove(0).get();
            return new Extracted<>((R) v, new Usage(100, 20));
        }
        @Override public <T> Extracted<T> one(String system, String user, Class<T> type) { return next(system, user); }
        @Override public <T> Extracted<List<T>> many(String system, String user, Class<T> type) { return next(system, user); }
    }

    ScriptedLlm llm;
    ValidatingExtractor loop;

    /** The same scripted model answers in both modes unless a test gives native its own. */
    static StructuredLlms both(StructuredLlm l) { return new StructuredLlms(l, l); }

    @BeforeEach
    void setUp() {
        llm = new ScriptedLlm();
        loop = new ValidatingExtractor();
    }

    private static InvoiceData good() { return new InvoiceData("ACME", "INV-2041", new BigDecimal("50.00"), "USD", List.of("2 x Widget")); }
    private static InvoiceData noCurrency() { return new InvoiceData("ACME", "INV-2041", new BigDecimal("50.00"), null, List.of()); }

    // ------------------------------------------------------------------ the loop

    @Test
    void aValidFirstAnswerCostsOneCallAndNeverRetries() {
        llm.then(good());
        var out = new InvoiceService(both(llm), loop).extract("ACME invoice", true);
        assertThat(out.valid()).isTrue();
        assertThat(out.attempts()).hasSize(1);
        assertThat(out.usage()).isEqualTo(new Usage(100, 20));
        assertThat(llm.users).containsExactly("ACME invoice");
        assertThat(llm.lastSystem).contains("use null");
    }

    @Test
    void aRuleFailureWithRetryOffReturnsTheViolationsAfterOneCall() {
        llm.then(noCurrency());
        var out = new InvoiceService(both(llm), loop).extract("ACME invoice", false);
        assertThat(out.valid()).isFalse();
        assertThat(out.violations()).containsExactly("currency is missing");
        assertThat(out.attempts()).hasSize(1);
        assertThat(out.value()).isNotNull();
    }

    @Test
    void aRuleFailureWithRetryOnSendsTheProblemsBackAndAcceptsTheFixedAnswer() {
        llm.then(noCurrency()).then(good());
        var out = new InvoiceService(both(llm), loop).extract("ACME invoice", true);
        assertThat(out.valid()).isTrue();
        assertThat(out.attempts()).hasSize(2);
        assertThat(out.attempts().get(0).violations()).containsExactly("currency is missing");
        assertThat(out.attempts().get(1).violations()).isEmpty();
        assertThat(out.usage()).as("tokens of BOTH attempts").isEqualTo(new Usage(200, 40));
        assertThat(llm.users.get(1)).startsWith("ACME invoice").contains("- currency is missing");
    }

    @Test
    void theLoopStopsAfterTwoAttemptsEvenIfStillWrong() {
        llm.then(noCurrency()).then(noCurrency()).then(good());
        var out = new InvoiceService(both(llm), loop).extract("x", true);
        assertThat(out.valid()).isFalse();
        assertThat(out.attempts()).hasSize(ValidatingExtractor.MAX_ATTEMPTS);
        assertThat(llm.script).as("the third scripted answer was never requested").hasSize(1);
    }

    @Test
    void anUnparseableReplyIsRetriedWithFeedbackAndItsErrorIsKept() {
        llm.thenThrow(new UnparseableOutput("Unexpected character 'S'")).then(good());
        var out = new InvoiceService(both(llm), loop).extract("x", true);
        assertThat(out.valid()).isTrue();
        assertThat(out.attempts().get(0).value()).isNull();
        assertThat(out.attempts().get(0).error()).isEqualTo("Unexpected character 'S'");
        assertThat(out.attempts().get(0).usage()).isEqualTo(Usage.NONE);
        assertThat(llm.users.get(1)).contains("the reply was not valid JSON for this type");
    }

    @Test
    void anUnparseableReplyWithRetryOffIsAnInvalidOutcomeNotAnException() {
        llm.thenThrow(new UnparseableOutput("bad"));
        var out = new InvoiceService(both(llm), loop).extract("x", false);
        assertThat(out.valid()).isFalse();
        assertThat(out.value()).isNull();
        assertThat(out.violations()).containsExactly("the reply was not valid JSON for this type");
    }

    @Test
    void anUpstreamFailureIsNotSwallowedByTheLoop() {
        llm.thenThrow(new IllegalStateException("401 from provider"));
        assertThatThrownBy(() -> new InvoiceService(both(llm), loop).extract("x", true)).isInstanceOf(IllegalStateException.class);
        assertThat(llm.users).as("no retry for an upstream failure").hasSize(1);
    }

    @Test
    void badInputNeverReachesTheModel() {
        assertThatThrownBy(() -> new InvoiceService(both(llm), loop).extract(" ", true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TriageService(both(llm), loop).triage(null, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ActionItemService(both(llm), loop).extract("", false)).isInstanceOf(IllegalArgumentException.class);
        assertThat(llm.users).isEmpty();
    }

    // ------------------------------------------------------------------ the other use cases

    @Test
    void triageReturnsEnumsAndRetriesAMissingSummary() {
        llm.then(new Triage(Category.BILLING, Priority.HIGH, " ")).then(new Triage(Category.BILLING, Priority.HIGH, "Charged twice."));
        var out = new TriageService(both(llm), loop).triage("I was charged twice", true);
        assertThat(out.valid()).isTrue();
        assertThat(out.value().category()).isEqualTo(Category.BILLING);
        assertThat(out.attempts().get(0).violations()).containsExactly("summary is missing");
    }

    @Test
    void actionItemsComeBackAsAListAndAnEmptyListIsValid() {
        llm.then(List.of(new ActionItem("Asha", "Send the deck", "Friday"), new ActionItem(null, "Book a room", null)));
        var out = new ActionItemService(both(llm), loop).extract("notes", false);
        assertThat(out.valid()).isTrue();
        assertThat(out.value()).hasSize(2);
        assertThat(out.value().get(1).owner()).isNull();

        llm.then(List.<ActionItem>of());
        var none = new ActionItemService(both(llm), loop).extract("just chatting", false);
        assertThat(none.valid()).isTrue();
        assertThat(none.value()).isEmpty();
    }

    @Test
    void anActionItemWithoutATaskIsRetried() {
        llm.then(List.of(new ActionItem("Asha", " ", null))).then(List.of(new ActionItem("Asha", "Send the deck", null)));
        var out = new ActionItemService(both(llm), loop).extract("notes", true);
        assertThat(out.valid()).isTrue();
        assertThat(llm.users.get(1)).contains("item 1: task is missing");
    }

    // ------------------------------------------------------------------ free labs

    @Test
    void theParseLabStripsFencesParsesAndChecksRules() {
        JsonCodec codec = new JsonCodec() {
            @SuppressWarnings("unchecked")
            @Override public <T> T read(String json, Class<T> type) {
                if (json.contains("broken")) throw new UnparseableOutput("Unexpected token");
                return (T) good();
            }
        };
        var svc = new ParseService(codec);
        var ok = svc.parse("```json\n{\"vendor\":\"ACME\"}\n```");
        assertThat(ok.ok()).isTrue();
        assertThat(ok.fencesRemoved()).isTrue();
        assertThat(ok.violations()).isEmpty();
        var bad = svc.parse("broken json");
        assertThat(bad.ok()).isFalse();
        assertThat(bad.error()).isEqualTo("Unexpected token");
        assertThat(bad.invoice()).isNull();
        assertThatThrownBy(() -> svc.parse(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void schemasReportATokenEstimateOfCharactersOverFour() {
        SchemaProvider fake = new SchemaProvider() {
            @Override public String jsonSchema(Class<?> type) { return "x".repeat(400); }
            @Override public String nativeSchema(Class<?> type) { return "strict-" + type.getSimpleName(); }
        };
        var all = new SchemaService(fake).all();
        assertThat(all).extracting("name").containsExactly("InvoiceData", "Triage", "ActionItem");
        assertThat(all).extracting("approxTokens").containsOnly(100);
        assertThat(all).extracting("nativeSchema").containsExactly("strict-InvoiceData", "strict-Triage", "strict-ActionItem");
    }

    // ------------------------------------------------------------------ provider-native mode

    @Test
    void theModePicksWhichModelPortAnswersAndLabelsTheOutcome() {
        var prompt = new ScriptedLlm().then(good());
        var nativeOut = new ScriptedLlm().then(good());
        var svc = new InvoiceService(new StructuredLlms(prompt, nativeOut), loop);

        var a = svc.extract("Invoice A", false);                                       // no mode given: prompt
        var b = svc.extract("Invoice B", false, StructuredMode.NATIVE);
        assertThat(a.mode()).isEqualTo("prompt");
        assertThat(b.mode()).isEqualTo("native");
        assertThat(prompt.users).containsExactly("Invoice A");
        assertThat(nativeOut.users).containsExactly("Invoice B");
    }

    @Test
    void nativeModeStillRunsTheBusinessRulesAndTheRetry() {
        // Shape is guaranteed by the provider, truth is not: a perfectly typed invoice with no currency still fails the rules and is retried with feedback.
        var nativeOut = new ScriptedLlm().then(noCurrency()).then(good());
        var out = new InvoiceService(new StructuredLlms(new ScriptedLlm(), nativeOut), loop).extract("Invoice", true, StructuredMode.NATIVE);
        assertThat(out.valid()).isTrue();
        assertThat(out.attempts()).hasSize(2);
        assertThat(out.attempts().get(0).violations()).isNotEmpty();
        assertThat(nativeOut.users.get(1)).contains("currency");
        assertThat(out.mode()).isEqualTo("native");
    }

    @Test
    void aNativeRefusalOrCutOffIsAFailedAttemptNotACrash() {
        var nativeOut = new ScriptedLlm().thenThrow(new UnparseableOutput("the model stopped with 'refusal'"));
        var out = new InvoiceService(new StructuredLlms(new ScriptedLlm(), nativeOut), loop).extract("Invoice", false, StructuredMode.NATIVE);
        assertThat(out.valid()).isFalse();
        assertThat(out.value()).isNull();
        assertThat(out.attempts().get(0).error()).contains("refusal");
    }

    @Test
    void theModeParserAcceptsOnlyTheTwoNames() {
        assertThat(StructuredMode.parse(null)).isEqualTo(StructuredMode.PROMPT);
        assertThat(StructuredMode.parse("  ")).isEqualTo(StructuredMode.PROMPT);
        assertThat(StructuredMode.parse(" Native ")).isEqualTo(StructuredMode.NATIVE);
        assertThatThrownBy(() -> StructuredMode.parse("json")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mode must be");
    }
}
