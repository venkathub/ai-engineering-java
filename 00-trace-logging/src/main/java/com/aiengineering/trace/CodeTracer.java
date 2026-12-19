package com.aiengineering.trace;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.util.function.Supplier;

/**
 * Records which of YOUR classes and methods ran for an API call, in order, with timings.
 *
 * <ul>
 *   <li><b>What</b>: wraps every call to a method of your controllers, services and adapters and notes class, method, duration and failure.</li>
 *   <li><b>Why</b>: spans show model and HTTP calls, but not WHICH of your Java methods caused them. This closes the gap, so a learner can
 *       follow a call from the controller down to the provider and back, class by class.</li>
 *   <li><b>When</b>: only while a traced API call is running (a trace id is in the logging MDC). Calls outside a request are not recorded.</li>
 *   <li><b>Where</b>: installed by {@link CodeTraceBeanPostProcessor}; the result lands in the same {@link TraceStore} as the spans.</li>
 *   <li><b>Who</b>: you read it in the API journal ("flow" lines) or in the {@code /trace/{id}} JSON ({@code calls}).</li>
 *   <li><b>Which</b>: names and timings only. Arguments and return values are NEVER recorded (they can hold personal data).</li>
 *   <li><b>How</b>: a Spring AOP {@code MethodInterceptor}. A thread-local counter gives the nesting depth of calls on one thread.</li>
 * </ul>
 * Limits: a method that calls another method of the SAME object ({@code this.other()}) bypasses the proxy and is not seen (a Spring AOP rule);
 * a method that returns a stream (Flux) is timed only until it returns, the stream's work continues later.
 */
final class CodeTracer implements MethodInterceptor {

    private final CallRecorder recorder;

    CodeTracer(Supplier<TraceStore> store) { this.recorder = new CallRecorder(store); }

    CodeTracer(CallRecorder recorder) { this.recorder = recorder; }

    @Override
    public Object invoke(MethodInvocation inv) throws Throwable {
        Method m = inv.getMethod();
        if (m.getDeclaringClass() == Object.class) return inv.proceed();
        Object target = inv.getThis();
        String type = ClassUtils.getUserClass(target == null ? m.getDeclaringClass() : target.getClass()).getName();
        return recorder.record(type, signature(m), m.getReturnType(), inv::proceed);
    }

    /** {@code ask(String,int)}: the name plus parameter types, so overloaded methods can be told apart. Never the values. */
    static String signature(Method m) {
        Class<?>[] p = m.getParameterTypes();
        StringBuilder b = new StringBuilder(m.getName()).append('(');
        for (int i = 0; i < p.length && i < 4; i++) b.append(i == 0 ? "" : ",").append(p[i].getSimpleName());
        if (p.length > 4) b.append(",...");
        return b.append(')').toString();
    }

    /** True for Flux/Mono/Publisher: the method returns at once and the real work happens while the stream is read. */
    static boolean isStream(Class<?> type) { return CallRecorder.isStream(type); }
}
