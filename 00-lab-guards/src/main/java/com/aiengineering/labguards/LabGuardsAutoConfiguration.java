package com.aiengineering.labguards;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Switches the lab guards on in every web module that has this library on its classpath. No code is needed in the module, only
 * {@code lab.security.*} properties. Registered through {@code META-INF/spring/...AutoConfiguration.imports}.
 * A module can still define its own {@link LabAccessFilter} or {@link ApiExceptionHandler} bean; then these defaults step aside.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class LabGuardsAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    LabAccessFilter labAccessFilter(Environment env) {
        return LabAccessFilter.fromEnvironment(env);
    }

    @Bean
    @ConditionalOnMissingBean
    ApiExceptionHandler apiExceptionHandler() {
        return new ApiExceptionHandler();
    }
}
