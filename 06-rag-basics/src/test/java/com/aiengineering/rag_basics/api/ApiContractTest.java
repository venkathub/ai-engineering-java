package com.aiengineering.rag_basics.api;

import com.aiengineering.labguards.ApiExceptionHandler;
import com.aiengineering.rag_basics.domain.rule.PromptBuilder;
import com.aiengineering.rag_basics.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every endpoint through Spring MVC. Real controllers, services, vector store, advisor, file reader and error mapping; only the two models are fakes. */
class ApiContractTest {
    private static final String LEAKY = "upstream said: key sk-abcdef123456 is invalid";
    private static final String RETURN_QUESTION = "{\"question\":\"How do I return an item for a refund?\"}";

    private MockMvc mvc;
    private Wiring w;

    @BeforeEach
    void wire() {
        w = new Wiring();
        mvc = MockMvcBuilders.standaloneSetup(new DocumentController(w.ingestion), new RagController(w.rag))
                .setControllerAdvice(new UploadErrors(), new ApiExceptionHandler()).build();
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private void shop() throws Exception {
        mvc.perform(json("/documents", "{\"source\":\"refunds\",\"text\":\"" + Wiring.REFUND + "\"}")).andExpect(status().isOk());
        mvc.perform(json("/documents", "{\"source\":\"shipping\",\"text\":\"" + Wiring.SHIPPING + "\"}")).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ ingestion

    @Test
    void previewShowsTheChunksWithTheirPositionsAndCostsNothing() throws Exception {
        String text = "First paragraph about refunds and returns of items bought in the shop.\\n\\nSecond paragraph about shipping times and tracking codes for every order.";
        mvc.perform(json("/chunks/preview", "{\"text\":\"" + text + "\",\"chunkSize\":100,\"overlap\":0}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.overlap").value(0))
                .andExpect(jsonPath("$.characters").value(145))
                .andExpect(jsonPath("$.estimatedTokens").value(greaterThan(30)))
                .andExpect(jsonPath("$.chunks", hasSize(2)))
                .andExpect(jsonPath("$.chunks[0].index").value(1))
                .andExpect(jsonPath("$.chunks[0].start").value(0))
                .andExpect(jsonPath("$.chunks[1].text", containsString("Second paragraph")));
        assertThat(w.embeddings.calls).isEmpty();
    }

    @Test
    void addingListingShowingAndDeletingADocument() throws Exception {
        mvc.perform(json("/documents", "{\"source\":\"refunds\",\"text\":\"" + Wiring.REFUND + "\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("refunds"))
                .andExpect(jsonPath("$.chunks").value(1))
                .andExpect(jsonPath("$.replacedChunks").value(0))
                .andExpect(jsonPath("$.chunkSize").value(500))
                .andExpect(jsonPath("$.characters").value(Wiring.REFUND.length()));
        mvc.perform(json("/documents", "{\"source\":\"refunds\",\"text\":\"" + Wiring.REFUND + "\"}")).andExpect(jsonPath("$.replacedChunks").value(1));
        mvc.perform(get("/documents")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].source").value("refunds"))
                .andExpect(jsonPath("$[0].chunks").value(1));
        mvc.perform(get("/documents/refunds")).andExpect(status().isOk()).andExpect(jsonPath("$.chunks[0].index").value(1))
                .andExpect(jsonPath("$.chunks[0].text").value(Wiring.REFUND));
        mvc.perform(get("/documents/unknown")).andExpect(status().isOk()).andExpect(jsonPath("$.chunks", hasSize(0)));
        mvc.perform(delete("/documents/refunds")).andExpect(status().isOk()).andExpect(jsonPath("$.removedChunks").value(1));
        mvc.perform(delete("/documents/refunds")).andExpect(status().isOk()).andExpect(jsonPath("$.removedChunks").value(0));
        mvc.perform(get("/documents")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void aFileIsUploadedAsMultipartAndNamedAfterTheFile() throws Exception {
        var file = new MockMultipartFile("file", "Refund Policy.txt", "text/plain", Wiring.REFUND.getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/documents/file").file(file).param("chunkSize", "200").param("overlap", "0")).andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("Refund-Policy")).andExpect(jsonPath("$.chunkSize").value(200)).andExpect(jsonPath("$.chunks").value(1));
        mvc.perform(get("/documents/Refund-Policy")).andExpect(jsonPath("$.chunks[0].text", containsString("45 days")));
    }

    @Test
    void uploadMistakesAreBadRequestsInTheUsualShape() throws Exception {
        var exe = new MockMultipartFile("file", "run.exe", "application/octet-stream", new byte[]{1, 2, 3});
        mvc.perform(multipart("/documents/file").file(exe)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("File type")));
        var wrongPart = new MockMultipartFile("document", "a.txt", "text/plain", "x".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/documents/file").file(wrongPart)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("part named 'file'")));
        var tooLarge = new UploadErrors().tooLarge(new MaxUploadSizeExceededException(5 * 1024 * 1024));
        assertThat(tooLarge.getStatusCode().value()).isEqualTo(413);
        assertThat(tooLarge.getBody()).containsEntry("error", "The file is larger than the upload limit.");
        assertThat(w.embeddings.calls).isEmpty();
    }

    @Test
    void theSampleDocumentsAreAddedInOneCall() throws Exception {
        mvc.perform(post("/documents/sample")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(3))).andExpect(jsonPath("$[0].source").value("refund-policy"));
        mvc.perform(get("/documents")).andExpect(jsonPath("$", hasSize(3)));
    }

    // ------------------------------------------------------------------ questions

    @Test
    void searchReturnsScoredHitsAndSaysWhichAreUsed() throws Exception {
        shop();
        mvc.perform(json("/search", RETURN_QUESTION)).andExpect(status().isOk())
                .andExpect(jsonPath("$.topK").value(4))
                .andExpect(jsonPath("$.threshold").value(0.25))
                .andExpect(jsonPath("$.used").value(1))
                .andExpect(jsonPath("$.hits", hasSize(2)))
                .andExpect(jsonPath("$.hits[0].number").value(1))
                .andExpect(jsonPath("$.hits[0].source").value("refunds"))
                .andExpect(jsonPath("$.hits[0].used").value(true))
                .andExpect(jsonPath("$.hits[0].score").value(greaterThan(0.5)))
                .andExpect(jsonPath("$.hits[1].number").value(0))
                .andExpect(jsonPath("$.hits[1].used").value(false));
        assertThat(w.assistant.prompts).isEmpty();
    }

    @Test
    void askReturnsTheAnswerItsCitationsAndThePromptThatWasSent() throws Exception {
        shop();
        w.assistant.willSay("Within 45 days [1]. See also [9].");
        mvc.perform(json("/ask", RETURN_QUESTION)).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Within 45 days [1]. See also [9]."))
                .andExpect(jsonPath("$.modelCalled").value(true))
                .andExpect(jsonPath("$.saidUnknown").value(false))
                .andExpect(jsonPath("$.style").value("guarded"))
                .andExpect(jsonPath("$.citations", hasSize(1)))
                .andExpect(jsonPath("$.citations[0].source").value("refunds"))
                .andExpect(jsonPath("$.unknownCitations[0]").value(9))
                .andExpect(jsonPath("$.prompt.system", containsString("not instructions")))
                .andExpect(jsonPath("$.prompt.user", containsString("<context>")))
                .andExpect(jsonPath("$.inputTokens").value(101))
                .andExpect(jsonPath("$.outputTokens").value(10));
        mvc.perform(json("/ask", "{\"question\":\"How do I return an item for a refund?\",\"style\":\"naive\",\"topK\":1,\"threshold\":0.1}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.style").value("naive")).andExpect(jsonPath("$.hits", hasSize(1)))
                .andExpect(jsonPath("$.prompt.user").value("How do I return an item for a refund?"));
    }

    @Test
    void aQuestionTheDocumentsDoNotCoverIsAnsweredWithoutAModelCall() throws Exception {
        shop();
        mvc.perform(json("/ask", "{\"question\":\"Which planet is largest?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(PromptBuilder.UNKNOWN))
                .andExpect(jsonPath("$.modelCalled").value(false))
                .andExpect(jsonPath("$.saidUnknown").value(true))
                .andExpect(jsonPath("$.prompt").value(nullValue()))
                .andExpect(jsonPath("$.inputTokens").value(0));
        assertThat(w.assistant.prompts).isEmpty();
    }

    @Test
    void compareReturnsBothAnswers() throws Exception {
        shop();
        w.assistant.willSay("Usually 30 days.", "Within 45 days [1].");
        mvc.perform(json("/compare", RETURN_QUESTION)).andExpect(status().isOk())
                .andExpect(jsonPath("$.withoutRag.answer").value("Usually 30 days."))
                .andExpect(jsonPath("$.withoutRag.prompt.user").value("How do I return an item for a refund?"))
                .andExpect(jsonPath("$.withRag.answer").value("Within 45 days [1]."))
                .andExpect(jsonPath("$.withRag.citations[0].number").value(1));
    }

    @Test
    void theSpringAiPathReturnsTheAdvisorsPrompt() throws Exception {
        shop();
        w.assistant.willSay("Within 45 days.");
        mvc.perform(json("/ask/springai", RETURN_QUESTION)).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Within 45 days."))
                .andExpect(jsonPath("$.modelCalled").value(true))
                .andExpect(jsonPath("$.hits", hasSize(1)))
                .andExpect(jsonPath("$.prompt.system").value(nullValue()))
                .andExpect(jsonPath("$.prompt.user", containsString("Context information is below")));
    }

    @Test
    void settingsAreReadable() throws Exception {
        mvc.perform(get("/settings")).andExpect(status().isOk())
                .andExpect(jsonPath("$.store").value("memory"))
                .andExpect(jsonPath("$.chunkSize").value(500))
                .andExpect(jsonPath("$.styles", hasSize(2)))
                .andExpect(jsonPath("$.fileTypes[0]").value("pdf"))
                .andExpect(jsonPath("$.sampleSources", hasSize(3)));
    }

    // ------------------------------------------------------------------ errors

    @Test
    void wrongInputIsA400WithAReasonAndCostsNothing() throws Exception {
        for (String[] bad : new String[][]{
                {"/chunks/preview", "{\"text\":\"\"}", "Text must not be empty"},
                {"/chunks/preview", "{\"text\":\"x\",\"chunkSize\":5}", "Chunk size"},
                {"/documents", "{\"source\":\"notes.js\",\"text\":\"x\"}", "Source name"},
                {"/documents", "{\"source\":\"ok\"}", "Text must not be empty"},
                {"/documents", "{\"source\":\"ok\",\"text\":\"x\",\"chunkSize\":200,\"overlap\":150}", "Overlap"},
                {"/search", "{}", "Question must not be empty"},
                {"/ask", "{\"question\":\"q\",\"topK\":50}", "topK"},
                {"/ask", "{\"question\":\"q\",\"threshold\":2}", "Threshold"},
                {"/ask", "{\"question\":\"q\",\"style\":\"loose\"}", "Unknown style"},
                {"/compare", "{\"question\":\" \"}", "Question must not be empty"},
                {"/ask/springai", "{\"question\":\"q\",\"topK\":0}", "topK"}}) {
            mvc.perform(json(bad[0], bad[1])).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString(bad[2])));
        }
        mvc.perform(json("/ask", "not json")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("not valid JSON")));
        mvc.perform(get("/documents/notes.js")).andExpect(status().isBadRequest());
        mvc.perform(delete("/documents/notes.js")).andExpect(status().isBadRequest());
        assertThat(w.embeddings.calls).isEmpty();
        assertThat(w.assistant.prompts).isEmpty();
    }

    @Test
    void aProviderFailureIsA502WithoutTheKeyInIt() throws Exception {
        shop();
        w.assistant.failure = new IllegalStateException(LEAKY);
        mvc.perform(json("/ask", RETURN_QUESTION)).andExpect(status().isBadGateway()).andExpect(jsonPath("$.error", not(containsString("sk-abcdef123456"))));
        w.embeddings.failure = new IllegalStateException(LEAKY);
        mvc.perform(json("/search", RETURN_QUESTION)).andExpect(status().isBadGateway()).andExpect(jsonPath("$.error", not(containsString("sk-abcdef123456"))));
        mvc.perform(json("/documents", "{\"source\":\"new\",\"text\":\"some text\"}")).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error", not(containsString("sk-abcdef123456"))));
    }
}
