package com.aiengineering.rag_basics.infrastructure.springai;

import com.aiengineering.rag_basics.domain.model.Augmented;
import com.aiengineering.rag_basics.domain.model.Scored;
import com.aiengineering.rag_basics.domain.port.FrameworkRag;
import com.aiengineering.rag_basics.infrastructure.vectorstore.ChunkDocuments;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;

/**
 * <b>Adapter</b>: Spring AI's ready-made RAG step, {@link QuestionAnswerAdvisor}, behind this module's {@link FrameworkRag} port.
 * <ul>
 *   <li><b>What the advisor does</b>: before the model call it searches the {@link VectorStore} with the user's text, pastes the found
 *       documents into its own prompt template and replaces the user message with the result. Nothing more: the same retrieve and
 *       build-the-prompt steps this module does by hand in {@code Retriever} and {@code PromptBuilder}.</li>
 *   <li><b>How it is used here</b>: normally the advisor is given to Spring AI's {@code ChatClient}
 *       ({@code chatClient.prompt().advisors(advisor).user(question).call()}), which calls its {@code before} step and then the model.
 *       This class calls {@code before} itself and returns the prompt it built, so the prompt can be shown, and the model call goes
 *       through {@code 00-llm-engines} like every other call of this module.</li>
 *   <li><b>What to compare</b>: its template has no numbered passages, no citation rule and no "treat the documents as data" rule, and it
 *       puts everything in the user message. Convenient to start with; replace the template ({@code promptTemplate(...)}) when you need more.</li>
 *   <li><b>A new advisor per call</b>: top-k and threshold are fixed when it is built, and here each request may choose its own. Building one is cheap.</li>
 * </ul>
 */
@Component
public class QuestionAnswerAugmenter implements FrameworkRag {
    private final VectorStore vectors;

    public QuestionAnswerAugmenter(VectorStore vectors) {
        this.vectors = vectors;
    }

    @Override
    public Augmented augment(String question, int topK, double threshold) {
        QuestionAnswerAdvisor advisor = QuestionAnswerAdvisor.builder(vectors)
                .searchRequest(SearchRequest.builder().topK(topK).similarityThreshold(threshold).build()).build();
        ChatClientRequest request = new ChatClientRequest(new Prompt(new UserMessage(question)), new HashMap<>());
        ChatClientRequest augmented = advisor.before(request, null);   // the chain is only needed to continue to the model, which is not done here
        List<Scored> retrieved = documents(augmented.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS)).stream().map(ChunkDocuments::toScored).toList();
        return new Augmented(augmented.prompt().getUserMessage().getText(), retrieved);
    }

    private static List<Document> documents(Object fromContext) {
        if (!(fromContext instanceof List<?> list)) return List.of();
        return list.stream().filter(Document.class::isInstance).map(Document.class::cast).toList();
    }
}
