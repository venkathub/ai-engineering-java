/**
 * <b>Application</b>: the use cases. {@code ChatService} runs one turn (load, trim, call, save); {@code SlidingWindowTrimmer} is the trimming policy.
 * Depends on the domain ports only: no Spring AI, no HTTP types, no SQL.
 */
package com.aiengineering.chat_memory.application;
