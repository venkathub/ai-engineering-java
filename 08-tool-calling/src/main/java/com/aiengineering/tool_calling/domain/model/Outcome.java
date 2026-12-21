package com.aiengineering.tool_calling.domain.model;

/**
 * What happened to one tool request.
 * <ul>
 *   <li>{@code EXECUTED}: the tool ran and returned a result.</li>
 *   <li>{@code FAILED}: the tool ran and reported a problem (no such order, the carrier did not answer).</li>
 *   <li>{@code INVALID}: unknown tool or arguments that do not fit the schema; nothing ran.</li>
 *   <li>{@code REFUSED}: the policy said no; nothing ran.</li>
 *   <li>{@code QUEUED}: the policy wants a person to approve; nothing ran yet.</li>
 *   <li>{@code SKIPPED}: the call limit of the request was reached; nothing ran.</li>
 * </ul>
 */
public enum Outcome { EXECUTED, FAILED, INVALID, REFUSED, QUEUED, SKIPPED }
