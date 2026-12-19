package com.aiengineering.prompt_engineering.application;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.plainllm.json.RecordJson;

import java.util.Set;

/**
 * Reads a native-mode reply. The provider guarantees the shape only when the reply FINISHED: after a refusal or at the token limit the text may not
 * match the schema, so the stop reason is checked before anything is parsed.
 */
final class NativeReplies {
    private static final Set<String> NOT_COMPLETE = Set.of("refusal", "max_tokens", "model_context_window_exceeded");

    private NativeReplies() {}

    /** @return null when the reply is complete, otherwise one sentence saying why it cannot be trusted */
    static String problem(ChatOutcome out) {
        String reason = out.finishReason();
        if (reason != null && NOT_COMPLETE.contains(reason)) return "the model stopped with '" + reason + "', so its JSON may be missing or incomplete";
        // Some engines do not surface a refusal as a stop reason; they just return no text.
        if (out.answer() == null || out.answer().isBlank()) return "the model returned no text (stop reason: " + reason + "), which can mean it declined to answer";
        return null;
    }

    /** @throws JsonReplyException when the text is not JSON of that type (which a native reply should never be, unless it did not finish) */
    static <T> T read(ChatOutcome out, Class<T> type) {
        return RecordJson.read(out.answer(), type);
    }
}
