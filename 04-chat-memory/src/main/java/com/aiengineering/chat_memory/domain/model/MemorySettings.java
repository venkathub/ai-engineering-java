package com.aiengineering.chat_memory.domain.model;

/** The settings in force, for the page and for Bruno: where history is kept, the default window and the limits. */
public record MemorySettings(String store, int defaultWindow, int maxWindow, int maxMessageChars, String system) {}
