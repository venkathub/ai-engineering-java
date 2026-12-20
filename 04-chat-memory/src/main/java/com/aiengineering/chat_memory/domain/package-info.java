/**
 * <b>Domain</b>: what chat memory IS, in plain Java. No Spring, no HTTP, no database driver, no provider SDK.
 * <ul>
 *   <li>{@code model}: a stored {@code Turn}, the {@code ConversationKey} that isolates one chat from another, and the result records.</li>
 *   <li>{@code port}: what the use cases NEED ({@code ConversationStore}, {@code HistoryTrimmer}, {@code Assistant}).</li>
 *   <li>{@code rule}: pure decisions ({@code SlidingWindow}, {@code TokenEstimate}, {@code Inputs}).</li>
 * </ul>
 */
package com.aiengineering.chat_memory.domain;
