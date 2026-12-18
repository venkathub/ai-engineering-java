/**
 * <b>Domain</b>: what this module talks about, with no framework in sight.
 * <ul>
 *   <li>{@code model}: plain records (a conversation, a token count, a probe result...).</li>
 *   <li>{@code port}: interfaces the domain NEEDS from the outside world (call an LLM, count tokens, list models).</li>
 *   <li>{@code rule}: validation and limits that hold no matter who calls or which provider answers.</li>
 * </ul>
 * Rule of thumb: nothing in here may import Spring, Spring AI, or the other layers (checked by {@code ArchitectureTest}).
 */
package com.aiengineering.llm_fundamentals.domain;
