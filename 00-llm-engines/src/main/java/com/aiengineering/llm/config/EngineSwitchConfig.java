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

    @Bean
    EngineController engineController(EngineSwitch engines) {
        return new EngineController(engines);
    }
}
