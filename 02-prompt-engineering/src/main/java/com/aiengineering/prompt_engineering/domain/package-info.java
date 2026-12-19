/**
 * <b>Domain</b>: what prompt engineering IS, in plain Java. No Spring, no HTTP, no provider SDK.
 * <ul>
 *   <li>{@code model}: small records ({@code RenderedPrompt}, {@code Example}, ...).</li>
 *   <li>{@code port}: interfaces the use cases NEED ({@code LlmChat}, {@code TemplateStore}, {@code TemplateRenderer}, {@code ExampleStore}).</li>
 *   <li>{@code rule}: pure functions that are easy to unit test ({@code Delimiters}, {@code Routing}, {@code Labels}, {@code Reasoning}, {@code Inputs}).</li>
 * </ul>
 */
package com.aiengineering.prompt_engineering.domain;

import com.aiengineering.llm.chat.LlmChat;
