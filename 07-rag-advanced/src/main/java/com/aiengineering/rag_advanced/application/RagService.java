package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Answer;
import com.aiengineering.rag_advanced.domain.model.Augmented;
import com.aiengineering.rag_advanced.domain.model.CitationCheck;
import com.aiengineering.rag_advanced.domain.model.ChunkStrategy;
import com.aiengineering.rag_advanced.domain.model.Comparison;
import com.aiengineering.rag_advanced.domain.model.Expanded;
import com.aiengineering.rag_advanced.domain.model.FrameworkAnswer;
import com.aiengineering.rag_advanced.domain.model.GroundedPrompt;
import com.aiengineering.rag_advanced.domain.model.Passage;
import com.aiengineering.rag_advanced.domain.model.Reply;
import com.aiengineering.rag_advanced.domain.model.Retrieval;
import com.aiengineering.rag_advanced.domain.model.Rewritten;
import com.aiengineering.rag_advanced.domain.model.SearchMode;
import com.aiengineering.rag_advanced.domain.model.SearchOptions;
import com.aiengineering.rag_advanced.domain.model.Settings;
import com.aiengineering.rag_advanced.domain.port.Assistant;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import com.aiengineering.rag_advanced.domain.port.FrameworkRag;
import com.aiengineering.rag_advanced.domain.rule.Inputs;
import com.aiengineering.rag_advanced.domain.rule.PromptBuilder;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The read side: question in, grounded answer with sources out. The answer steps are those of module 06; what is new is how the
 * passages are found ({@link Retriever}).
 * <ul>
 *   <li><b>{@link #search}</b> runs the retrieval alone and returns what every stage did. Look here first when an answer is wrong.</li>
 *   <li><b>{@link #ask}</b>: retrieve → build the prompt ({@link PromptAssembler}) → ask the model ({@link Assistant}) → check the
 *       citations ({@link CitationChecker}). When the retrieval found nothing usable, the agreed "I don't know" is returned and the
 *       answer call is not made.</li>
 *   <li><b>{@link #compare}</b> answers the same question twice: with plain vector search, and with the switches of the request.</li>
 *   <li><b>The rewritten question is the one answered</b>: the model that writes the answer does not see the conversation either.</li>
 * </ul>
 */
@Service
public class RagService {
    private final Retriever retriever;
    private final QueryRewriter rewriter;
    private final QueryExpander expander;
    private final PromptAssembler prompts;
    private final Assistant assistant;
    private final CitationChecker citations;
    private final FrameworkRag framework;
    private final ChunkStore store;
    private final RagDefaults defaults;

    public RagService(Retriever retriever, QueryRewriter rewriter, QueryExpander expander, PromptAssembler prompts, Assistant assistant, CitationChecker citations,
                      FrameworkRag framework, ChunkStore store, RagDefaults defaults) {
        this.retriever = retriever;
        this.rewriter = rewriter;
        this.expander = expander;
        this.prompts = prompts;
        this.assistant = assistant;
        this.citations = citations;
        this.framework = framework;
        this.store = store;
        this.defaults = defaults;
    }

    /** Checks every value of a request and fills in the defaults. {@code expand} is a number of extra wordings; null or 0 turns it off. */
    public SearchOptions options(String tenant, String source, String question, List<String> history, String mode, Boolean rewrite, Integer expand, Boolean rerank,
                                 Integer topK, Double threshold) {
        return new SearchOptions(Inputs.tenant(tenant), Inputs.sourceFilter(source), Inputs.question(question), Inputs.history(history), SearchMode.parse(mode),
                Boolean.TRUE.equals(rewrite), Inputs.expand(expand), Boolean.TRUE.equals(rerank), Inputs.topK(topK, defaults.topK()),
                Inputs.threshold(threshold, defaults.threshold()));
    }

    public Retrieval search(SearchOptions options) {
        return retriever.retrieve(options);
    }

    public Answer ask(SearchOptions options) {
        return answer(retriever.retrieve(options));
    }

    /** Twice the retrieval and up to two answer calls. */
    public Comparison compare(SearchOptions options) {
        return new Comparison(options.question(), answer(retriever.retrieve(options.basic())), answer(retriever.retrieve(options)));
    }

    private Answer answer(Retrieval found) {
        if (found.used() == 0) return new Answer(found.question(), PromptBuilder.UNKNOWN, false, true, found, List.of(), List.of(), null, 0, 0);
        List<Passage> passages = found.passages();
        GroundedPrompt prompt = prompts.grounded(found.searched(), passages);
        Reply reply = assistant.reply(prompt);
        String text = text(reply);
        CitationCheck check = citations.check(text, passages);
        return new Answer(found.question(), text, true, check.saidUnknown(), found, check.citations(), check.unknown(), prompt, reply.inputTokens(), reply.outputTokens());
    }

    /** The rewrite step on its own: one chat call when there is history, none otherwise. */
    public Rewritten rewrite(String question, List<String> history) {
        return rewriter.rewrite(Inputs.question(question), Inputs.history(history));
    }

    /** The expand step on its own: one chat call. */
    public Expanded expand(String question, Integer count) {
        int n = Inputs.expand(count);
        return expander.expand(Inputs.question(question), n == 0 ? defaults.expand() : n);
    }

    /** Retrieval and prompt by Spring AI's {@code RetrievalAugmentationAdvisor}; the answer call is this module's own. */
    public FrameworkAnswer askWithFramework(String tenant, String question, List<String> history, Boolean rewrite, Integer expand, Integer topK, Double threshold) {
        String who = Inputs.tenant(tenant);
        String clean = Inputs.question(question);
        Augmented augmented = framework.augment(who, clean, Inputs.history(history), Boolean.TRUE.equals(rewrite), Inputs.expand(expand),
                Inputs.topK(topK, defaults.topK()), Inputs.threshold(threshold, defaults.threshold()));
        if (augmented.retrieved().isEmpty()) return new FrameworkAnswer(who, clean, PromptBuilder.UNKNOWN, false, List.of(), null, 0, 0);
        GroundedPrompt prompt = new GroundedPrompt(null, augmented.prompt());
        Reply reply = assistant.reply(prompt);
        return new FrameworkAnswer(who, clean, text(reply), true, augmented.retrieved(), prompt, reply.inputTokens(), reply.outputTokens());
    }

    public Settings settings() {
        return new Settings(store.name(), ChunkStrategy.names(), SearchMode.names(), defaults.chunkSize(), defaults.overlap(), defaults.childSize(), defaults.topK(),
                defaults.candidates(), defaults.threshold(), defaults.expand(), defaults.rerankMin(), Inputs.TEXT_MAX, defaults.maxDocuments(),
                defaults.maxChunksPerDocument(), List.copyOf(SampleCorpus.documents().keySet()),
                List.copyOf(SampleCorpus.documents().get(SampleCorpus.NORTHWIND).keySet()));
    }

    /** An empty reply is a failed call, not an answer: reported as a server-side fault instead of being shown as blank text. */
    private static String text(Reply reply) {
        if (reply == null || reply.text() == null || reply.text().isBlank()) {
            throw new IllegalStateException("The model returned no text" + (reply == null || reply.finishReason() == null ? "." : " (stop reason: " + reply.finishReason() + ")."));
        }
        return reply.text().strip();
    }
}
