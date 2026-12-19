package com.aiengineering.llm.config;

import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.trace.CallRecorder;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;

/**
 * <b>What</b>: connects every {@link EngineRouter} to the API journal. <b>Why</b>: a router is a JDK proxy built by a static factory, never a Spring
 * bean, so the bean-wrapping tracer cannot see it; without this the flow jumps from the fallback decorator straight to the engine and hides which
 * engine was picked. <b>When</b>: at start-up; removed again on shutdown so a second application context in one JVM (tests) starts clean.
 */
final class RouterTracing implements InitializingBean, DisposableBean {
    private final CallRecorder recorder;

    RouterTracing(CallRecorder recorder) { this.recorder = recorder; }

    @Override
    public void afterPropertiesSet() {
        EngineRouter.observeWith((type, call, returnType, next) -> recorder.record(type, call, returnType, next::run));
    }

    @Override
    public void destroy() { EngineRouter.observeWith(null); }
}
