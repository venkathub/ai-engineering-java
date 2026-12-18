/**
 * <b>Infrastructure</b>: adapters that implement the domain ports against real systems.
 * <ul>
 *   <li>{@code springai}: the Spring AI {@code ChatClient} (the app's configured chat model, streaming included).</li>
 *   <li>{@code anthropic}: Anthropic's HTTP API for what Spring AI does not wrap (limits, free token counts, sampling).</li>
 *   <li>{@code openai}: a second provider for the side-by-side comparison.</li>
 * </ul>
 * Swapping a provider or adding one means adding an adapter here; no other layer changes.
 */
package com.aiengineering.llm_fundamentals.infrastructure;
