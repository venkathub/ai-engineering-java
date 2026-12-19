package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.labguards.ApiExceptionHandler;
import com.aiengineering.llm_fundamentals.application.ProviderRegistry;
import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.plainllm.model.ModelRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProviderModelControllerTest {
    private final ModelRef openai = new ModelRef("openai", "gpt-4o-mini");
    private MockMvc mvc;

    private static ChatProvider provider(String id, ModelRef ref) {
        return new ChatProvider() {
            @Override public String id() { return id; }
            @Override public String displayName() { return id; }
            @Override public String model() { return ref.get(); }
            @Override public String configuredModel() { return ref.configured(); }
            @Override public String modelNotice() { return ref.notice(); }
            @Override public String modelSuggestion() { return ref.suggestion(); }
            @Override public void useModel(String m) { ref.use(m); }
            @Override public void resetModel() { ref.reset(); }
            @Override public ChatOutcome call(String prompt) { return null; }
        };
    }

    @BeforeEach
    void wire() {
        var fixed = new ChatProvider() {                                   // a provider that keeps the defaults: no runtime change
            @Override public String id() { return "fixed"; }
            @Override public String displayName() { return "Fixed"; }
            @Override public String model() { return "m"; }
            @Override public ChatOutcome call(String prompt) { return null; }
        };
        var registry = new ProviderRegistry(List.of(provider("openai", openai), fixed));
        mvc = MockMvcBuilders.standaloneSetup(new ProviderModelController(registry)).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test
    void statusListsEveryProviderWithItsCurrentAndConfiguredModel() throws Exception {
        mvc.perform(get("/lab/models/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("openai")).andExpect(jsonPath("$[0].model").value("gpt-4o-mini")).andExpect(jsonPath("$[0].replaced").value(false))
                .andExpect(jsonPath("$[1].id").value("fixed"));
    }

    @Test
    void useAppliesAModelAndResetGoesBack() throws Exception {
        mvc.perform(post("/lab/models/use").param("provider", "openai").param("model", "gpt-5-mini")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].model").value("gpt-5-mini")).andExpect(jsonPath("$[0].configuredModel").value("gpt-4o-mini"))
                .andExpect(jsonPath("$[0].replaced").value(true)).andExpect(jsonPath("$[0].notice").value(containsString("by you")));
        mvc.perform(post("/lab/models/reset")).andExpect(status().isOk()).andExpect(jsonPath("$[0].model").value("gpt-4o-mini")).andExpect(jsonPath("$[0].replaced").value(false));
    }

    @Test
    void badInputIsA400NotACrash() throws Exception {
        mvc.perform(post("/lab/models/use").param("provider", "nope").param("model", "x")).andExpect(status().isBadRequest());
        mvc.perform(post("/lab/models/use").param("provider", "openai").param("model", "bad model;rm -rf")).andExpect(status().isBadRequest());
        mvc.perform(post("/lab/models/use").param("provider", "openai").param("model", "  ")).andExpect(status().isBadRequest());
        mvc.perform(post("/lab/models/use").param("provider", "fixed").param("model", "other")).andExpect(status().isBadRequest());
    }
}
