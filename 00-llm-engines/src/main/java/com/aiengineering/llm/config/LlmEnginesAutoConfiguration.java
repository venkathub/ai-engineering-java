package com.aiengineering.llm.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;

/**
 * Switches on everything this module provides, in any app that has it on the classpath.
 * <ul>
 *   <li><b>What</b>: the engine switch, the Claude chat (three engines behind one port), and, when the app also has Spring AI's OpenAI
 *       starter, the OpenAI chat; plus {@code /engine} and {@code /lab/engine}.</li>
 *   <li><b>Why</b>: an app must not need to know how a model is reached. Adding this module is the whole setup.</li>
 *   <li><b>Where</b>: listed in {@code META-INF/spring/...AutoConfiguration.imports}. Each part is its own class so a fix touches one file.</li>
 * </ul>
 */
@AutoConfiguration(after = com.aiengineering.trace.TraceAutoConfiguration.class)   // the router tracing bean needs the trace recorder to exist first
@PropertySource("classpath:llm-engines-defaults.properties")   // key, model, token cap, engine, retired-model mode: set once, for every module
@Import({EngineSwitchConfig.class, AnthropicEngineConfig.class, OpenAiEngineConfig.class, ProviderGatewaysConfig.class})
public class LlmEnginesAutoConfiguration {
}
