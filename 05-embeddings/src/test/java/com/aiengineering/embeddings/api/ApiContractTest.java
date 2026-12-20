package com.aiengineering.embeddings.api;

import com.aiengineering.embeddings.support.FakeEmbedder;
import com.aiengineering.embeddings.support.Wiring;
import com.aiengineering.labguards.ApiExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every endpoint through Spring MVC. Real controllers, services, cache, in-memory store and error mapping; only the embedding model is a fake. */
class ApiContractTest {
    private static final String LEAKY = "upstream said: key sk-abcdef123456 is invalid";
    private static final String FAQ = "[\"Our refund policy allows returns\",\"Reset your password on the login page\",\"Shipping and delivery of a parcel\"]";

    private MockMvc mvc;
    private FakeEmbedder model;

    @BeforeEach
    void wire() {
        model = new FakeEmbedder();
        var w = new Wiring(model);
        mvc = MockMvcBuilders.standaloneSetup(new EmbeddingController(w.embeddings), new IndexController(w.indexes)).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    // ------------------------------------------------------------------ vectors

    @Test
    void vectorDescribesTheVectorAndSaysWhenItCameFromTheCache() throws Exception {
        mvc.perform(json("/vector", "{\"text\":\"refund money\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("fake-small"))
                .andExpect(jsonPath("$.dimensions").value(16))
                .andExpect(jsonPath("$.bytes").value(64))
                .andExpect(jsonPath("$.norm").value(closeTo(1.0, 1e-6)))
                .andExpect(jsonPath("$.first", hasSize(8)))
                .andExpect(jsonPath("$.inputTokens").value(2))
                .andExpect(jsonPath("$.cached").value(false));
        mvc.perform(json("/vector", "{\"text\":\"refund money\"}")).andExpect(jsonPath("$.cached").value(true)).andExpect(jsonPath("$.inputTokens").value(0));
        mvc.perform(json("/vector", "{\"text\":\"refund money\",\"dimensions\":8,\"model\":\"fake-small\"}")).andExpect(jsonPath("$.dimensions").value(8));
    }

    @Test
    void compareReturnsAllThreeMeasuresAndTheKeywordOverlap() throws Exception {
        mvc.perform(json("/compare", "{\"a\":\"money back\",\"b\":\"refund returns\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.cosine").value(closeTo(1.0, 1e-6)))
                .andExpect(jsonPath("$.dot").value(closeTo(1.0, 1e-6)))
                .andExpect(jsonPath("$.euclidean").value(closeTo(0.0, 1e-3)))
                .andExpect(jsonPath("$.keywordOverlap").value(0.0))
                .andExpect(jsonPath("$.inputTokens").value(4));
    }

    @Test
    void rankListsEveryTextWithItsPlaceByMeaningAndByWords() throws Exception {
        mvc.perform(json("/rank", "{\"query\":\"money back please\",\"texts\":" + FAQ + "}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.measure").value("cosine"))
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.results[0].text").value("Our refund policy allows returns"))
                .andExpect(jsonPath("$.results[0].rank").value(1))
                .andExpect(jsonPath("$.results[0].keywordRank").isNumber())
                .andExpect(jsonPath("$.providerCalls").value(1));
        mvc.perform(json("/rank", "{\"query\":\"money back please\",\"texts\":" + FAQ + ",\"measure\":\"euclidean\"}"))
                .andExpect(jsonPath("$.measure").value("euclidean")).andExpect(jsonPath("$.cacheHits").value(4)).andExpect(jsonPath("$.providerCalls").value(0));
    }

    @Test
    void batchDimensionsAndGroupsReportTheirFigures() throws Exception {
        mvc.perform(json("/batch", "{\"texts\":" + FAQ + "}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.batched.providerCalls").value(1)).andExpect(jsonPath("$.oneByOne.providerCalls").value(3)).andExpect(jsonPath("$.sameVectors").value(true));
        mvc.perform(json("/dimensions", "{\"query\":\"money back\",\"texts\":" + FAQ + ",\"sizes\":[8]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.fullDimensions").value(16)).andExpect(jsonPath("$.rows", hasSize(2)))
                .andExpect(jsonPath("$.rows[0].dimensions").value(8)).andExpect(jsonPath("$.rows[0].bytesPerVector").value(32)).andExpect(jsonPath("$.rows[1].sameOrderAsFull").value(true));
        mvc.perform(json("/groups", "{\"texts\":[\"refund money\",\"password reset\",\"money back\"],\"threshold\":0.9}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups", hasSize(2))).andExpect(jsonPath("$.groups[0]", hasSize(2)))
                .andExpect(jsonPath("$.matrix", hasSize(3))).andExpect(jsonPath("$.matrix[0]", hasSize(3)))
                .andExpect(jsonPath("$.texts", hasSize(3))).andExpect(jsonPath("$.closest.a").value("refund money")).andExpect(jsonPath("$.pairs", hasSize(1)));
    }

    // ------------------------------------------------------------------ free endpoints

    @Test
    void mathSettingsAndCacheNeedNoModel() throws Exception {
        mvc.perform(json("/math", "{\"a\":[3,4],\"b\":[6,8]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.cosine").value(closeTo(1.0, 1e-9))).andExpect(jsonPath("$.dot").value(50.0)).andExpect(jsonPath("$.euclidean").value(5.0));
        mvc.perform(get("/settings")).andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultModel").value("fake-small")).andExpect(jsonPath("$.models['fake-large']").value(32)).andExpect(jsonPath("$.measures", hasSize(3)));
        mvc.perform(get("/cache")).andExpect(status().isOk()).andExpect(jsonPath("$.entries").value(0)).andExpect(jsonPath("$.maxEntries").value(100));
        assertThat(model.calls).isEmpty();
        mvc.perform(json("/vector", "{\"text\":\"refund\"}"));
        mvc.perform(get("/cache")).andExpect(jsonPath("$.entries").value(1)).andExpect(jsonPath("$.misses").value(1));
        mvc.perform(delete("/cache")).andExpect(status().isOk()).andExpect(jsonPath("$.entries").value(0)).andExpect(jsonPath("$.misses").value(0));
    }

    // ------------------------------------------------------------------ the index

    @Test
    void anIndexIsFilledSearchedShownListedAndDeleted() throws Exception {
        mvc.perform(json("/index/faq/items", "{\"texts\":" + FAQ + "}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.index").value("faq")).andExpect(jsonPath("$.added").value(3)).andExpect(jsonPath("$.items").value(3))
                .andExpect(jsonPath("$.model").value("fake-small")).andExpect(jsonPath("$.dimensions").value(16));
        mvc.perform(json("/index/faq/search", "{\"query\":\"money back please\",\"topK\":1}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.hits", hasSize(1))).andExpect(jsonPath("$.hits[0].text").value("Our refund policy allows returns"))
                .andExpect(jsonPath("$.hits[0].score").isNumber()).andExpect(jsonPath("$.scanned").value(3)).andExpect(jsonPath("$.topK").value(1));
        mvc.perform(json("/index/faq/search", "{\"query\":\"cat dog pet\",\"minScore\":0.5}")).andExpect(jsonPath("$.hits", hasSize(0)));
        mvc.perform(get("/index/faq")).andExpect(status().isOk()).andExpect(jsonPath("$.info.items").value(3)).andExpect(jsonPath("$.texts", hasSize(3)));
        mvc.perform(get("/index")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].name").value("faq"));
        mvc.perform(delete("/index/faq")).andExpect(status().isOk()).andExpect(jsonPath("$.removedItems").value(3));
        mvc.perform(delete("/index/faq")).andExpect(status().isOk()).andExpect(jsonPath("$.removedItems").value(0));
        mvc.perform(get("/index/faq")).andExpect(jsonPath("$.info.items").value(0)).andExpect(jsonPath("$.texts", hasSize(0)));
    }

    @Test
    void mixingModelsInOneIndexIsABadRequestThatExplainsWhy() throws Exception {
        mvc.perform(json("/index/faq/items", "{\"texts\":[\"refund\"]}")).andExpect(status().isOk());
        mvc.perform(json("/index/faq/items", "{\"texts\":[\"password\"],\"model\":\"fake-large\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("cannot be compared")));
    }

    // ------------------------------------------------------------------ errors

    @Test
    void badInputIsA400WithAReasonAndCostsNothing() throws Exception {
        mvc.perform(json("/vector", "{\"text\":\" \"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("Text")));
        mvc.perform(json("/vector", "{\"text\":\"x\",\"model\":\"gpt-anything\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("Model must be one of")));
        mvc.perform(json("/vector", "{\"text\":\"x\",\"dimensions\":4}")).andExpect(status().isBadRequest());
        mvc.perform(json("/rank", "{\"query\":\"q\",\"texts\":[]}")).andExpect(status().isBadRequest());
        mvc.perform(json("/rank", "{\"query\":\"q\",\"texts\":[\"a\"],\"measure\":\"manhattan\"}")).andExpect(status().isBadRequest());
        mvc.perform(json("/batch", "{\"texts\":[\"one\"]}")).andExpect(status().isBadRequest());
        mvc.perform(json("/dimensions", "{\"query\":\"q\",\"texts\":[\"a\",\"b\"]}")).andExpect(status().isBadRequest());
        mvc.perform(json("/groups", "{\"texts\":[\"a\",\"b\"],\"threshold\":3}")).andExpect(status().isBadRequest());
        mvc.perform(json("/math", "{\"a\":[1],\"b\":[1,2]}")).andExpect(status().isBadRequest());
        mvc.perform(json("/index/bad name/search", "{\"query\":\"q\"}")).andExpect(status().isBadRequest());
        mvc.perform(json("/index/faq/search", "{\"query\":\"q\",\"topK\":0}")).andExpect(status().isBadRequest());
        mvc.perform(json("/vector", "{not json")).andExpect(status().isBadRequest());
        assertThat(model.calls).as("every one of these was refused before the model").isEmpty();
    }

    @Test
    void aProviderFailureIsA502ThatDoesNotLeakTheKey() throws Exception {
        model.failure = new IllegalStateException(LEAKY);
        mvc.perform(json("/vector", "{\"text\":\"refund\"}")).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").exists()).andExpect(jsonPath("$.error", not(containsString("sk-abcdef123456"))));
        mvc.perform(json("/index/faq/items", "{\"texts\":[\"refund\"]}")).andExpect(status().isBadGateway());
        mvc.perform(get("/index")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void anIndexNameThatLooksLikeAStaticFileIsABadRequest() throws Exception {
        // A name must never look like a static file: the access filter treats .js, .html, .css and .ico paths differently, so such names do not exist.
        mvc.perform(json("/index/notes.js/items", "{\"texts\":[\"refund\"]}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("Index name")));
        mvc.perform(get("/index/notes.js")).andExpect(status().isBadRequest());
        mvc.perform(delete("/index/notes.js")).andExpect(status().isBadRequest());
        mvc.perform(get("/index/page.html")).andExpect(status().isBadRequest());
        assertThat(model.calls).isEmpty();
    }

    @Test
    void switchingAnIndexToTheSmallerModelExplainsTheRealReason() throws Exception {
        mvc.perform(json("/index/big/items", "{\"texts\":[\"refund\"],\"model\":\"fake-large\"}")).andExpect(status().isOk());
        mvc.perform(json("/index/big/items", "{\"texts\":[\"password\"],\"model\":\"fake-small\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("cannot be compared"))).andExpect(jsonPath("$.error", not(containsString("Dimensions must be"))));
    }
}
