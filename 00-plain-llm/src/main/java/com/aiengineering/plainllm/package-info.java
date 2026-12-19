/**
 * <b>Plain-Java LLM toolkit</b>: everything the course does with Spring AI, done by hand so you can see what the framework saves you.
 * <ul>
 *   <li>{@code AnthropicMessages}: the Messages API over the JDK {@code HttpClient} (timeouts, retries, streaming, token usage).</li>
 *   <li>{@code template.Templates}: {name} placeholders filled in one pass.</li>
 *   <li>{@code json.RecordSchema} and {@code json.RecordJson}: a JSON schema from a Java record, and parsing a reply back into one.</li>
 * </ul>
 * No Spring and no Spring AI on this module's classpath. Only Jackson, Micrometer's observation API (for tracing) and SLF4J.
 */
package com.aiengineering.plainllm;
