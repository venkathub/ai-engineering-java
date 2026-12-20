package com.aiengineering.rag_advanced.api;

import com.aiengineering.labguards.ApiExceptionHandler;
import com.aiengineering.rag_advanced.domain.model.Augmented;
import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.domain.rule.PromptBuilder;
import com.aiengineering.rag_advanced.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every endpoint through Spring MVC: real controllers, services, pipeline and error mapping. The two models and the database are fakes. */
class ApiContractTest {
    private static final String LEAKY = "upstream said: key sk-abcdef123456 is invalid";
    private static final String WASH = "{\"tenant\":\"northwind\",\"question\":\"How do I wash my jacket?\"}";

    private MockMvc mvc;
    private Wiring w;

    @BeforeEach
    void wire() {
        w = new Wiring();
        mvc = MockMvcBuilders.standaloneSetup(new DocumentController(w.ingestion), new RagController(w.rag, w.scoreboard)).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private void sample() throws Exception {
        mvc.perform(post("/documents/sample")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(7)));
    }

    // ------------------------------------------------------------------ ingestion

    @Test
    void previewShowsThePiecesOfAStrategyAndCostsNothing() throws Exception {
        String text = "## Tent\\nA two-person tent that weighs 1.9 kg. The warranty is 5 years and covers poles, seams and zips. Sand damage is not covered.\\n\\n## Stove\\nA gas stove.";
        mvc.perform(json("/chunks/preview", "{\"text\":\"" + text + "\",\"strategy\":\"parent-child\",\"chunkSize\":500,\"overlap\":0,\"childSize\":100}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("parent-child"))
                .andExpect(jsonPath("$.chunkSize").value(500))
                .andExpect(jsonPath("$.childSize").value(100))
                .andExpect(jsonPath("$.distinctContexts").value(2))
                .andExpect(jsonPath("$.searchedTokens").value(greaterThan(20)))
                .andExpect(jsonPath("$.pieces.length()").value(greaterThan(2)))
                .andExpect(jsonPath("$.pieces[0].index").value(1))
                .andExpect(jsonPath("$.pieces[0].section").value("Tent"))
                .andExpect(jsonPath("$.pieces[0].text", containsString("Tent\n")))
                .andExpect(jsonPath("$.pieces[0].context", containsString("not covered.")));
        mvc.perform(json("/chunks/preview", "{\"text\":\"" + text + "\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.strategy").value("headings"))
                .andExpect(jsonPath("$.pieces", hasSize(2)));
        mvc.perform(json("/chunks/preview", "{\"text\":\"x\",\"strategy\":\"semantic\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("parent-child")));
        assertThat(w.embeddings.calls).isEmpty();
    }

    @Test
    void addingListingShowingAndDeletingADocumentAlwaysNamesTheTenant() throws Exception {
        mvc.perform(json("/documents", "{\"tenant\":\"acme\",\"source\":\"notes\",\"text\":\"## Hours\\nOpen 9 to 5.\\n\\n## Parking\\nBehind the shop.\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.tenant").value("acme"))
                .andExpect(jsonPath("$.source").value("notes"))
                .andExpect(jsonPath("$.strategy").value("headings"))
                .andExpect(jsonPath("$.chunks").value(2))
                .andExpect(jsonPath("$.replacedChunks").value(0));
        mvc.perform(get("/documents").param("tenant", "acme")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].source").value("notes")).andExpect(jsonPath("$[0].chunks").value(2)).andExpect(jsonPath("$[0].tenant").value("acme"));
        mvc.perform(get("/documents").param("tenant", "globex")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/documents/notes").param("tenant", "acme")).andExpect(status().isOk())
                .andExpect(jsonPath("$.chunks", hasSize(2)))
                .andExpect(jsonPath("$.chunks[0].index").value(1))
                .andExpect(jsonPath("$.chunks[0].section").value("Hours"))
                .andExpect(jsonPath("$.chunks[0].text").value("Hours\nOpen 9 to 5."))
                .andExpect(jsonPath("$.chunks[1].context").value("Parking\nBehind the shop."));
        mvc.perform(get("/documents/notes").param("tenant", "globex")).andExpect(status().isOk()).andExpect(jsonPath("$.chunks", hasSize(0)));
        mvc.perform(delete("/documents/notes").param("tenant", "globex")).andExpect(status().isOk()).andExpect(jsonPath("$.removedChunks").value(0));
        mvc.perform(delete("/documents/notes").param("tenant", "acme")).andExpect(status().isOk()).andExpect(jsonPath("$.removedChunks").value(2));
        mvc.perform(get("/documents").param("tenant", "acme")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void aRequestWithoutATenantOrWithABadValueIsA400ThatSaysWhy() throws Exception {
        mvc.perform(get("/documents")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("tenant")));
        mvc.perform(get("/documents/notes")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("tenant")));
        mvc.perform(delete("/documents/notes")).andExpect(status().isBadRequest());
        mvc.perform(json("/documents", "{\"source\":\"notes\",\"text\":\"x\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("tenant")));
        mvc.perform(json("/documents", "{\"tenant\":\"acme\",\"source\":\"my notes\",\"text\":\"x\"}")).andExpect(status().isBadRequest());
        mvc.perform(json("/documents", "{\"tenant\":\"acme' OR '1'='1\",\"source\":\"notes\",\"text\":\"x\"}")).andExpect(status().isBadRequest());
        mvc.perform(json("/search", "{\"question\":\"q\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("tenant")));
        mvc.perform(json("/ask", "{\"tenant\":\"northwind\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("empty")));
        mvc.perform(json("/ask", "{\"tenant\":\"northwind\",\"question\":\"q\",\"mode\":\"bm25\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("hybrid")));
        mvc.perform(json("/search", "{\"tenant\":\"northwind\",\"question\":\"q\",\"expand\":9}")).andExpect(status().isBadRequest());
        mvc.perform(json("/compare", "{\"tenant\":\"northwind\",\"question\":\"q\",\"topK\":0}")).andExpect(status().isBadRequest());
        mvc.perform(json("/ask/springai", "{\"tenant\":\"northwind\",\"question\":\"q\",\"threshold\":2}")).andExpect(status().isBadRequest());
        mvc.perform(json("/rewrite", "{\"history\":[\"a\"]}")).andExpect(status().isBadRequest());
        mvc.perform(json("/expand", "{\"question\":\"q\",\"count\":4}")).andExpect(status().isBadRequest());
        assertThat(w.embeddings.calls).isEmpty();
        assertThat(w.assistant.prompts).isEmpty();
    }

    // ------------------------------------------------------------------ questions

    @Test
    void searchReturnsWhatEveryStageDid() throws Exception {
        sample();
        w.assistant.expandsTo("Cleaning a waterproof jacket");
        mvc.perform(json("/search", "{\"tenant\":\"northwind\",\"question\":\"How do I wash my jacket?\",\"mode\":\"hybrid\",\"expand\":1,\"rerank\":true}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.tenant").value("northwind"))
                .andExpect(jsonPath("$.question").value("How do I wash my jacket?"))
                .andExpect(jsonPath("$.searched").value("How do I wash my jacket?"))
                .andExpect(jsonPath("$.mode").value("hybrid"))
                .andExpect(jsonPath("$.queries", hasSize(2)))
                .andExpect(jsonPath("$.steps[*].name", contains("expand", "search", "fuse", "rerank", "select")))
                .andExpect(jsonPath("$.steps[3].detail", containsString("order was kept")))
                .andExpect(jsonPath("$.helperCalls").value(2))
                .andExpect(jsonPath("$.helperInputTokens").value(greaterThan(0)))
                .andExpect(jsonPath("$.embeddingCalls").value(2))
                .andExpect(jsonPath("$.used").value(greaterThan(0)))
                .andExpect(jsonPath("$.candidates[0].number").value(1))
                .andExpect(jsonPath("$.candidates[0].source").value("care-guide"))
                .andExpect(jsonPath("$.candidates[0].section").value("Washing waterproof jackets"))
                .andExpect(jsonPath("$.candidates[0].text", containsString("30 degrees")))
                .andExpect(jsonPath("$.candidates[0].context", containsString("30 degrees")))
                .andExpect(jsonPath("$.candidates[0].vectorRank").value(1))
                .andExpect(jsonPath("$.candidates[0].vectorScore").value(greaterThan(0.1)))
                .andExpect(jsonPath("$.candidates[0].keywordRank").value(1))
                .andExpect(jsonPath("$.candidates[0].fusedRank").value(1))
                .andExpect(jsonPath("$.candidates[0].rerankScore").value(nullValue()))
                .andExpect(jsonPath("$.passages").doesNotExist());
    }

    @Test
    void askAnswersWithCheckedCitationsAndShowsThePrompt() throws Exception {
        sample();
        w.assistant.willSay("At 30 degrees [1], see [8].");
        mvc.perform(json("/ask", WASH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.question").value("How do I wash my jacket?"))
                .andExpect(jsonPath("$.answer").value("At 30 degrees [1], see [8]."))
                .andExpect(jsonPath("$.modelCalled").value(true))
                .andExpect(jsonPath("$.saidUnknown").value(false))
                .andExpect(jsonPath("$.citations", hasSize(1)))
                .andExpect(jsonPath("$.citations[0].number").value(1))
                .andExpect(jsonPath("$.citations[0].source").value("care-guide"))
                .andExpect(jsonPath("$.unknownCitations[0]").value(8))
                .andExpect(jsonPath("$.prompt.system", containsString("only the numbered passages")))
                .andExpect(jsonPath("$.prompt.user", containsString("[1] (source: care-guide)")))
                .andExpect(jsonPath("$.inputTokens").value(101))
                .andExpect(jsonPath("$.outputTokens").value(10))
                .andExpect(jsonPath("$.retrieval.mode").value("vector"))
                .andExpect(jsonPath("$.retrieval.helperCalls").value(0))
                .andExpect(jsonPath("$.retrieval.candidates[0].number").value(1));
    }

    @Test
    void askWithoutAnythingFoundSaysSoWithoutAModelCall() throws Exception {
        sample();
        mvc.perform(json("/ask", "{\"tenant\":\"northwind\",\"question\":\"What is the capital of France?\",\"mode\":\"hybrid\",\"rerank\":true}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(PromptBuilder.UNKNOWN))
                .andExpect(jsonPath("$.modelCalled").value(false))
                .andExpect(jsonPath("$.saidUnknown").value(true))
                .andExpect(jsonPath("$.prompt").value(nullValue()))
                .andExpect(jsonPath("$.retrieval.used").value(0));
        mvc.perform(json("/ask", "{\"tenant\":\"nobody\",\"question\":\"How do I wash my jacket?\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.modelCalled").value(false));
        assertThat(w.assistant.prompts).isEmpty();
    }

    @Test
    void theSameQuestionGetsEachTenantsOwnAnswerSource() throws Exception {
        sample();
        String q = "\"question\":\"How many days do I have to return an item for a refund?\"";
        mvc.perform(json("/ask", "{\"tenant\":\"northwind\"," + q + "}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.prompt.user", containsString("45 days"))).andExpect(jsonPath("$.prompt.user", not(containsString("14 days"))));
        mvc.perform(json("/ask", "{\"tenant\":\"globex\"," + q + "}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.prompt.user", containsString("14 days"))).andExpect(jsonPath("$.prompt.user", not(containsString("45 days"))));
    }

    @Test
    void compareReturnsTheBasicAndTheAdvancedAnswerSideBySide() throws Exception {
        sample();
        w.assistant.rewritesTo("How long is the warranty of the Trailhead 2 tent?").willSay("Basic [1].", "Advanced [1].");
        mvc.perform(json("/compare", "{\"tenant\":\"northwind\",\"question\":\"How long is its warranty?\",\"history\":[\"Tell me about the Trailhead 2 tent.\"],\"mode\":\"hybrid\",\"rewrite\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question").value("How long is its warranty?"))
                .andExpect(jsonPath("$.basic.answer").value("Basic [1]."))
                .andExpect(jsonPath("$.basic.retrieval.mode").value("vector"))
                .andExpect(jsonPath("$.basic.retrieval.helperCalls").value(0))
                .andExpect(jsonPath("$.advanced.answer").value("Advanced [1]."))
                .andExpect(jsonPath("$.advanced.retrieval.mode").value("hybrid"))
                .andExpect(jsonPath("$.advanced.retrieval.searched").value("How long is the warranty of the Trailhead 2 tent?"))
                .andExpect(jsonPath("$.advanced.retrieval.steps[0].name").value("rewrite"))
                .andExpect(jsonPath("$.advanced.retrieval.helperCalls").value(1));
    }

    @Test
    void theSpringAiPathReturnsWhatTheAdvisorRetrievedAndThePromptItBuilt() throws Exception {
        StoredChunk chunk = new StoredChunk("id", "globex", "returns-and-shipping", 2, "Shipping", "Delivery takes 7 to 10 business days.", "Delivery takes 7 to 10 business days.");
        w.frameworkResult = new Augmented("Context information is below.\nDelivery takes 7 to 10 business days.", List.of(new Scored(chunk, 0.45)));
        w.assistant.willSay("7 to 10 business days.");
        mvc.perform(json("/ask/springai", "{\"tenant\":\"globex\",\"question\":\"How long does it take?\",\"history\":[\"Do you ship?\"],\"rewrite\":true,\"expand\":1}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.tenant").value("globex"))
                .andExpect(jsonPath("$.answer").value("7 to 10 business days."))
                .andExpect(jsonPath("$.modelCalled").value(true))
                .andExpect(jsonPath("$.retrieved", hasSize(1)))
                .andExpect(jsonPath("$.retrieved[0].score").value(0.45))
                .andExpect(jsonPath("$.retrieved[0].chunk.section").value("Shipping"))
                .andExpect(jsonPath("$.retrieved[0].chunk.source").value("returns-and-shipping"))
                .andExpect(jsonPath("$.prompt.user", containsString("Context information is below.")))
                .andExpect(jsonPath("$.inputTokens").value(101));
        assertThat(w.frameworkCalls).containsExactly("globex|How long does it take?|1|true|1|3|" + Wiring.THRESHOLD);
    }

    @Test
    void rewriteAndExpandCanBeCalledOnTheirOwn() throws Exception {
        mvc.perform(json("/rewrite", "{\"question\":\"How long is its warranty?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.standalone").value("How long is its warranty?")).andExpect(jsonPath("$.modelCalled").value(false)).andExpect(jsonPath("$.changed").value(false));
        w.assistant.rewritesTo("How long is the tent's warranty?").expandsTo("Tent warranty period\nHow many years is the tent covered?");
        mvc.perform(json("/rewrite", "{\"question\":\"How long is its warranty?\",\"history\":[\"Tell me about the tent.\"]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.question").value("How long is its warranty?"))
                .andExpect(jsonPath("$.standalone").value("How long is the tent's warranty?"))
                .andExpect(jsonPath("$.changed").value(true)).andExpect(jsonPath("$.modelCalled").value(true))
                .andExpect(jsonPath("$.inputTokens").value(101)).andExpect(jsonPath("$.outputTokens").value(10));
        mvc.perform(json("/expand", "{\"question\":\"How long is the tent's warranty?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.queries", hasSize(3)))
                .andExpect(jsonPath("$.queries[0]").value("How long is the tent's warranty?"))
                .andExpect(jsonPath("$.queries[1]").value("Tent warranty period"))
                .andExpect(jsonPath("$.inputTokens").value(102));
    }

    @Test
    void theScoreboardNeedsTheSampleAndIsFreeOfChatCallsUnlessAsked() throws Exception {
        mvc.perform(json("/scoreboard", "{}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("/documents/sample")));
        sample();
        mvc.perform(post("/scoreboard")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows", hasSize(3)))
                .andExpect(jsonPath("$.rows[0].technique").value("vector"))
                .andExpect(jsonPath("$.rows[0].questions").value(10))
                .andExpect(jsonPath("$.rows[0].hitAt1").isNumber())
                .andExpect(jsonPath("$.rows[0].hitAt3").isNumber())
                .andExpect(jsonPath("$.rows[0].meanReciprocal").isNumber())
                .andExpect(jsonPath("$.rows[2].chatCalls").value(0))
                .andExpect(jsonPath("$.details", hasSize(10)))
                .andExpect(jsonPath("$.details[0].question").value("How much is NW-3717?"))
                .andExpect(jsonPath("$.details[0].why").isString())
                .andExpect(jsonPath("$.details[0].rank.keyword").value(1));
        assertThat(w.assistant.prompts).isEmpty();
        mvc.perform(json("/scoreboard", "{\"withModel\":true}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows", hasSize(5)))
                .andExpect(jsonPath("$.rows[4].technique").value("hybrid + rewrite + rerank"))
                .andExpect(jsonPath("$.rows[4].chatCalls").value(11));
    }

    @Test
    void theSettingsListTheDefaultsTheChoicesAndTheSampleTenants() throws Exception {
        mvc.perform(get("/settings")).andExpect(status().isOk())
                .andExpect(jsonPath("$.store").value("fake"))
                .andExpect(jsonPath("$.strategies", contains("fixed", "headings", "parent-child")))
                .andExpect(jsonPath("$.modes", contains("vector", "keyword", "hybrid")))
                .andExpect(jsonPath("$.chunkSize").value(500)).andExpect(jsonPath("$.overlap").value(50)).andExpect(jsonPath("$.childSize").value(200))
                .andExpect(jsonPath("$.topK").value(3)).andExpect(jsonPath("$.candidates").value(8)).andExpect(jsonPath("$.threshold").value(Wiring.THRESHOLD))
                .andExpect(jsonPath("$.expand").value(2)).andExpect(jsonPath("$.rerankMin").value(3)).andExpect(jsonPath("$.textMax").value(50000))
                .andExpect(jsonPath("$.tenants", contains("northwind", "globex")))
                .andExpect(jsonPath("$.sampleSources", hasSize(6)));
    }

    // ------------------------------------------------------------------ failures

    @Test
    void aFailingModelIsA502ThatDoesNotRepeatWhatTheProviderSaid() throws Exception {
        sample();
        w.assistant.failure = new IllegalStateException(LEAKY);
        mvc.perform(json("/ask", WASH)).andExpect(status().isBadGateway()).andExpect(jsonPath("$.error", not(containsString("sk-abcdef123456"))));
        mvc.perform(json("/search", "{\"tenant\":\"northwind\",\"question\":\"q\",\"rerank\":true,\"mode\":\"keyword\",\"source\":\"spare-parts\",\"expand\":1}"))
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.error", not(containsString("sk-abcdef123456"))));
        mvc.perform(json("/rewrite", "{\"question\":\"q\",\"history\":[\"a\"]}")).andExpect(status().isBadGateway());
        w.assistant.failure = null;
        w.embeddings.failure = new IllegalStateException(LEAKY);
        mvc.perform(json("/search", WASH)).andExpect(status().isBadGateway()).andExpect(jsonPath("$.error", not(containsString("sk-abcdef123456"))));
        mvc.perform(json("/documents", "{\"tenant\":\"acme\",\"source\":\"new\",\"text\":\"some text\"}")).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error", not(containsString("sk-abcdef123456"))));
        mvc.perform(json("/search", "{\"tenant\":\"northwind\",\"question\":\"How much is NW-3717?\",\"mode\":\"keyword\"}")).andExpect(status().isOk());   // keyword search needs no embedding
    }
}
