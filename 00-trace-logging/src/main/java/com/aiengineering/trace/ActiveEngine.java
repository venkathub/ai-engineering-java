package com.aiengineering.trace;

/**
 * Tells the API journal which LLM engine is selected right now (springai, plain or sdk).
 * <ul>
 *   <li><b>What</b>: a one-method view of the app's engine switch.</li>
 *   <li><b>Why</b>: this module cannot depend on the engine code, yet every journal entry should say which engine was selected,
 *       including calls that make no model request (token counting, listing models, the engine endpoint itself).</li>
 *   <li><b>How</b>: an app that has an engine switch defines one bean, e.g. {@code engines::current}. Apps without one need nothing.</li>
 * </ul>
 */
@FunctionalInterface
public interface ActiveEngine {
    /** The selected engine name, or null when unknown. */
    String current();
}
