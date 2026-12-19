package com.aiengineering.trace;

import org.springframework.ai.chat.client.ChatClientCustomizer;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.List;

/**
 * Switches on end-to-end tracing logs in every module that has this library on its classpath.
 *
 * <ul>
 *   <li><b>What</b>: (1) HTTP request filter with a trace id, (2) a log line for every Spring AI observation
 *       (chat client, model call, tool call, embedding, vector store), (3) full prompt/response logging via {@link SimpleLoggerAdvisor}.</li>
 *   <li><b>Why</b>: LLM apps are hard to debug because the interesting part happens inside a black box. These logs show the whole journey.</li>
 *   <li><b>When</b>: learning and local debugging. In production keep (1) and (2), turn (3) off - prompts can contain personal data.</li>
 *   <li><b>Where</b>: auto-registered through META-INF/spring/...AutoConfiguration.imports; no code needed in modules.</li>
 *   <li><b>Who</b>: you, reading the console in IntelliJ. Filter the console by a trace id to follow one request.</li>
 *   <li><b>Which</b>: levels are controlled in each module's application.yml ({@code logging.level.*}).</li>
 *   <li><b>How</b>: Spring Boot discovers this class; beans below are added automatically.</li>
 * </ul>
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class TraceAutoConfiguration {

    @Bean
    SpringAiEngineFilter springAiEngineFilter() {
        return new SpringAiEngineFilter();
    }

    @Bean
    TraceStore traceStore() { return new TraceStore(); }

    @Bean
    TraceSpanHandler traceSpanHandler(TraceStore store) { return new TraceSpanHandler(store); }

    /** LEARNING ONLY: exposes prompts as JSON. Disable with lab.trace.enabled=false. */
    @Bean
    @ConditionalOnProperty(name = "lab.trace.enabled", matchIfMissing = true)
    TraceController traceController(TraceStore store) { return new TraceController(store); }

    /**
     * Settings of the API journal file (one entry per API call, see {@link ApiJournal}).
     * lab.journal.enabled=true | lab.journal.max-body-chars=4000 | lab.journal.include-prompt-text=false | lab.journal.style=simple|detailed | lab.journal.file=logs/api-journal-NAME.log
     */
    @Bean
    FilterRegistrationBean<RequestTraceFilter> requestTraceFilter(TraceStore store, Environment env, ObjectProvider<ActiveEngine> engine) {
        var journal = new ApiJournal.Settings(
                env.getProperty("lab.journal.enabled", Boolean.class, true),
                Math.max(env.getProperty("lab.journal.max-body-chars", Integer.class, 4000), 0),
                env.getProperty("lab.journal.include-prompt-text", Boolean.class, false),
                "detailed".equalsIgnoreCase(env.getProperty("lab.journal.style", "simple")));
        var reg = new FilterRegistrationBean<>(new RequestTraceFilter(store, journal, engine.getIfAvailable()));
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 10); // first in the chain so every later log line has the trace id
        return reg;
    }

    /**
     * Class and method traceability: wraps your own beans so each call shows up in the API journal's "flow".
     * lab.journal.trace-code=true | lab.journal.code-packages=com.aiengineering (comma separated)
     * Static on purpose: a post-processor must exist before other beans; the TraceStore is looked up lazily.
     */
    @Bean
    static CodeTraceBeanPostProcessor codeTraceBeanPostProcessor(Environment env, ObjectProvider<TraceStore> store) {
        boolean on = env.getProperty("lab.journal.enabled", Boolean.class, true) && env.getProperty("lab.journal.trace-code", Boolean.class, true);
        List<String> packages = Arrays.stream(env.getProperty("lab.journal.code-packages", "com.aiengineering").split(",")).map(String::trim).filter(p -> !p.isEmpty()).toList();
        return new CodeTraceBeanPostProcessor(new CallRecorder(store::getObject), packages, on);
    }

    /** For code Spring cannot wrap (static factories, steps inside one method): {@code recorder.record(type, method, returnType, body)}. */
    @Bean
    CallRecorder callRecorder(TraceStore store) { return new CallRecorder(() -> store); }

    @Bean
    ObservationLoggingHandler observationLoggingHandler() {
        return new ObservationLoggingHandler();
    }

    /** Applied to every injected ChatClient.Builder: logs the full prompt going out and the full response coming back (DEBUG). */
    @Bean
    ChatClientCustomizer promptResponseLogging(TraceStore store) {
        return builder -> builder.defaultAdvisors(new SimpleLoggerAdvisor(), new PromptCaptureAdvisor(store));
    }
}
