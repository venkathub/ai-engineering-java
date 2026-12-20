package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.HistoryTrimmer;
import com.aiengineering.chat_memory.domain.rule.SlidingWindow;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The trimming policy in use: keep the last N messages ({@link SlidingWindow} holds the rule).
 * <b>Why a bean around a static rule</b>: as a bean it is a step of its own in the API journal, so you can see WHEN trimming happens in a turn
 * (after the history is loaded, before the model is called) and replace it without touching {@code ChatService}.
 */
@Component
public class SlidingWindowTrimmer implements HistoryTrimmer {
    @Override
    public Selection select(List<Turn> history, int limit) {
        return SlidingWindow.keep(history, limit);
    }
}
