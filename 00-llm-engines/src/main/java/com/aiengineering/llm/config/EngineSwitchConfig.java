package com.aiengineering.llm.config;

import com.aiengineering.llm.api.EngineController;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.trace.ActiveEngine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * <b>What</b>: the one switch that says which engine answers (springai | plain | sdk), the page endpoints that flip it, and the hook that
 * lets the API journal print the engine on every entry. <b>Why</b>: every engine router in the app reads this one bean, so one click switches all.
 */
@Configuration(proxyBeanMethods = false)
class EngineSwitchConfig {

    /** The start value is {@code app.llm.engine} (env LLM_ENGINE); the lab page can change it at runtime, a restart returns to this value. */
    @Bean
    EngineSwitch engineSwitch(@Value("${app.llm.engine:springai}") String initial) {
        return new EngineSwitch(EngineSwitch.ALL, initial);
    }

    @Bean
    ActiveEngine activeEngine(EngineSwitch engines) {
        return engines::current;
    }

    /** Only when the API journal is on the classpath AND running (it supplies the recorder): every routed call then shows in the flow. */
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnBean(com.aiengineering.trace.CallRecorder.class)
    RouterTracing routerTracing(com.aiengineering.trace.CallRecorder recorder) {
        return new RouterTracing(recorder);
    }

    /** Which provider answers modules 02 and 03: OpenAI is on offer only when the OpenAI adapters are on the classpath. */
    @Bean
    com.aiengineering.llm.chat.ProviderSwitch providerSwitch(org.springframework.beans.factory.ObjectProvider<com.aiengineering.llm.chat.OpenAiChat> openAi,
                                                           org.springframework.beans.factory.ObjectProvider<com.aiengineering.llm.chat.GatewayChats> gateways) {
        java.util.List<String> names = new java.util.ArrayList<>(java.util.List.of(com.aiengineering.llm.chat.ProviderSwitch.ANTHROPIC));
        if (openAi.getIfAvailable() != null) names.add(com.aiengineering.llm.chat.ProviderSwitch.OPENAI);
        var gw = gateways.getIfAvailable(() -> com.aiengineering.llm.chat.GatewayChats.NONE);
        names.addAll(gw.byId().keySet());                                    // OpenCode, AICredits...: only those with a key exist here
        return new com.aiengineering.llm.chat.ProviderSwitch(names, gw.labels());
    }

    @Bean
    com.aiengineering.llm.api.ProviderController providerController(com.aiengineering.llm.chat.ProviderSwitch providers) {
        return new com.aiengineering.llm.api.ProviderController(providers);
    }

    @Bean
    EngineController engineController(EngineSwitch engines) {
        return new EngineController(engines);
    }
}
