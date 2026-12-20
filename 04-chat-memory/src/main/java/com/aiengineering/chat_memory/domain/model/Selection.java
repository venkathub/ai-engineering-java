package com.aiengineering.chat_memory.domain.model;

import java.util.List;

/** What a trimmer decided: the turns to send again, and how many older ones it left out. The store still holds all of them. */
public record Selection(List<Turn> kept, int dropped) {
    public Selection {
        kept = List.copyOf(kept);
    }
}
