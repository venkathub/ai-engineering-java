/**
 * <b>Domain</b>: what structured output IS, in plain Java. No Spring, no HTTP, no provider SDK.
 * <ul>
 *   <li>{@code model}: the target records ({@code InvoiceData}, {@code Triage}, {@code ActionItem}) and result records ({@code Outcome}, {@code Attempt}).</li>
 *   <li>{@code port}: what the use cases NEED ({@code StructuredLlm}, {@code SchemaProvider}, {@code JsonCodec}).</li>
 *   <li>{@code rule}: pure checks ({@code InvoiceRules}, {@code TriageRules}, {@code ActionRules}, {@code Json}, {@code RetryMessage}, {@code Inputs}).</li>
 * </ul>
 */
package com.aiengineering.structured_output.domain;
