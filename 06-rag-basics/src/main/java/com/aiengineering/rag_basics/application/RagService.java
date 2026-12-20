package com.aiengineering.rag_basics.application;

import com.aiengineering.rag_basics.domain.model.Answer;
import com.aiengineering.rag_basics.domain.model.Augmented;
import com.aiengineering.rag_basics.domain.model.CitationCheck;
import com.aiengineering.rag_basics.domain.model.Comparison;
import com.aiengineering.rag_basics.domain.model.FrameworkAnswer;
import com.aiengineering.rag_basics.domain.model.GroundedPrompt;
import com.aiengineering.rag_basics.domain.model.PlainAnswer;
import com.aiengineering.rag_basics.domain.model.PromptStyle;
import com.aiengineering.rag_basics.domain.model.Reply;
import com.aiengineering.rag_basics.domain.model.Retrieval;
import com.aiengineering.rag_basics.domain.model.Settings;
import com.aiengineering.rag_basics.domain.port.Assistant;
import com.aiengineering.rag_basics.domain.port.ChunkStore;
import com.aiengineering.rag_basics.domain.port.FrameworkRag;
import com.aiengineering.rag_basics.domain.rule.Inputs;
import com.aiengineering.rag_basics.domain.rule.PromptBuilder;
import com.aiengineering.rag_basics.domain.rule.Relevance;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The read side of RAG: question in, grounded answer with sources out.
 * <ul>
 *   <li><b>The steps</b> of {@link #ask}: retrieve ({@link Retriever}) → build the prompt ({@link PromptAssembler}) → ask the model
 *       ({@link Assistant}) → check the citations ({@link CitationChecker}). Each is a bean, so each is a line in the API journal.</li>
 *   <li><b>Nothing relevant, no model call</b>: when no chunk passes the threshold the agreed "I don't know" sentence is returned at once.
 *       It is cheaper, and a model given no context tends to answer from memory anyway.</li>
 *   <li><b>{@link #compare}</b> asks the same question with and without the documents, so the effect of grounding is seen, not assumed.</li>
 *   <li><b>{@link #askWithFramework}</b> lets Spring AI's {@code QuestionAnswerAdvisor} do the retrieve-and-build-prompt part. Same idea,
 *       its own prompt template: compare the two prompts.</li>
 * </ul>
 */
@Service
public class RagService {
    private final Retriever retriever;
    private final Assistant assistant;
    private final FrameworkRag framework;
    private final ChunkStore store;
    private final RagDefaults defaults;
    private final PromptAssembler prompts;
    private final CitationChecker citations;

    public RagService(Retriever retriever, PromptAssembler prompts, Assistant assistant, CitationChecker citations, FrameworkRag framework, ChunkStore store,
                      RagDefaults defaults) {
        this.prompts = prompts;
        this.citations = citations;
        this.retriever = retriever;
        this.assistant = assistant;
        this.framework = framework;
        this.store = store;
        this.defaults = defaults;
    }

    /** Retrieval only: one embedding call, no chat model. */
    public Retrieval search(String question, Integer topK, Double threshold) {
        return retriever.retrieve(Inputs.question(question), Inputs.topK(topK, defaults.topK()), Inputs.threshold(threshold, defaults.threshold()));
    }

    public Answer ask(String question, Integer topK, Double threshold, String style) {
        PromptStyle how = PromptStyle.parse(style);
        Retrieval found = search(question, topK, threshold);
        return answer(found, how);
    }

    private Answer answer(Retrieval found, PromptStyle style) {
        if (found.used() == 0) {
            return new Answer(found.question(), PromptBuilder.UNKNOWN, false, true, style.wire(), found.hits(), List.of(), List.of(), null, 0, 0);
        }
        GroundedPrompt prompt = prompts.grounded(found.question(), found.usedHits(), style);
        Reply reply = assistant.reply(prompt);
        String text = text(reply);
        CitationCheck check = citations.check(text, found.usedHits());
        return new Answer(found.question(), text, true, check.saidUnknown(), style.wire(), found.hits(), check.citations(), check.unknown(), prompt,
                reply.inputTokens(), reply.outputTokens());
    }

    /** Two model calls: the bare question, then the grounded one (which makes none of its own when nothing relevant was found). */
    public Comparison compare(String question, Integer topK, Double threshold) {
        Retrieval found = search(question, topK, threshold);
        GroundedPrompt bare = prompts.plain(found.question());
        Reply reply = assistant.reply(bare);
        PlainAnswer without = new PlainAnswer(text(reply), bare, reply.inputTokens(), reply.outputTokens());
        return new Comparison(found.question(), without, answer(found, PromptStyle.GUARDED));
    }

    public FrameworkAnswer askWithFramework(String question, Integer topK, Double threshold) {
        String clean = Inputs.question(question);
        int k = Inputs.topK(topK, defaults.topK());
        double min = Inputs.threshold(threshold, defaults.threshold());
        Augmented augmented = framework.augment(clean, k, min);
        // The advisor applies the threshold itself, so everything it returned was used.
        Retrieval found = Relevance.judge(clean, k, 0, augmented.retrieved());
        if (found.used() == 0) return new FrameworkAnswer(clean, PromptBuilder.UNKNOWN, false, found.hits(), null, 0, 0);
        GroundedPrompt prompt = new GroundedPrompt(null, augmented.prompt());
        Reply reply = assistant.reply(prompt);
        return new FrameworkAnswer(clean, text(reply), true, found.hits(), prompt, reply.inputTokens(), reply.outputTokens());
    }

    public Settings settings() {
        return new Settings(store.name(), defaults.chunkSize(), defaults.overlap(), defaults.topK(), defaults.threshold(), PromptStyle.names(), Inputs.FILE_TYPES,
                Inputs.TEXT_MAX, defaults.maxDocuments(), defaults.maxChunksPerDocument(), List.copyOf(SampleCorpus.documents().keySet()));
    }

    /** An empty reply is a failed call, not an answer: reported as a server-side fault instead of being shown as blank text. */
    private static String text(Reply reply) {
        if (reply == null || reply.text() == null || reply.text().isBlank()) {
            throw new IllegalStateException("The model returned no text" + (reply == null || reply.finishReason() == null ? "." : " (stop reason: " + reply.finishReason() + ")."));
        }
        return reply.text().strip();
    }
}
