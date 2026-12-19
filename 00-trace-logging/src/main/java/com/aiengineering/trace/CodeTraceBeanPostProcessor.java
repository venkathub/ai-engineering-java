package com.aiengineering.trace;

import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.web.bind.annotation.ControllerAdvice;

import jakarta.servlet.Filter;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.function.Supplier;

/**
 * Wraps your own Spring beans so {@link CodeTracer} can record their method calls.
 *
 * <ul>
 *   <li><b>What</b>: after a bean is built, replaces it by a thin proxy (a subclass that forwards to the real object and notes each call).</li>
 *   <li><b>Why</b>: gives class and method traceability without touching your code: no annotations, no manual logging lines.</li>
 *   <li><b>When</b>: once per bean at start-up. Switch off with {@code lab.journal.trace-code=false} (or {@code lab.journal.enabled=false}).</li>
 *   <li><b>Where</b>: only beans whose class is in {@code lab.journal.code-packages} (default {@code com.aiengineering}),
 *       never this library itself, Spring's own beans, configuration classes, filters, or final classes (those cannot be wrapped).</li>
 *   <li><b>Who</b>: Spring calls this for every bean; modules need no code.</li>
 *   <li><b>Which</b>: controllers, services and adapters, the classes a learner wants to follow.</li>
 *   <li><b>How</b>: {@link ProxyFactory} with {@code proxyTargetClass=true}, so beans injected by class still work.</li>
 * </ul>
 */
final class CodeTraceBeanPostProcessor implements BeanPostProcessor {

    private static final String LIBRARY_PACKAGE = "com.aiengineering.trace.";

    private final CodeTracer tracer;
    private final List<String> packages;
    private final boolean active;

    CodeTraceBeanPostProcessor(Supplier<TraceStore> store, List<String> packages, boolean active) {
        this(new CallRecorder(store), packages, active);
    }

    CodeTraceBeanPostProcessor(CallRecorder recorder, List<String> packages, boolean active) {
        this.tracer = new CodeTracer(recorder);
        this.packages = packages.stream().map(p -> p.endsWith(".") ? p : p + ".").toList();
        this.active = active;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        return active && shouldWrap(bean) ? wrap(bean) : bean;
    }

    boolean shouldWrap(Object bean) {
        Class<?> c = bean.getClass();
        String name = c.getName();
        if (name.startsWith(LIBRARY_PACKAGE) || packages.stream().noneMatch(name::startsWith)) return false;
        if (AopUtils.isAopProxy(bean) || c.isSynthetic() || c.isHidden() || c.isAnonymousClass() || Modifier.isFinal(c.getModifiers())) return false;
        if (c.isAnnotationPresent(Configuration.class) || c.isAnnotationPresent(ControllerAdvice.class) || c.isAnnotationPresent(ConfigurationProperties.class)) return false;
        return !(bean instanceof Filter || bean instanceof BeanPostProcessor || bean instanceof BeanFactoryPostProcessor);
    }

    private Object wrap(Object bean) {
        ProxyFactory pf = new ProxyFactory(bean);
        pf.setProxyTargetClass(true);
        pf.addAdvice(tracer);
        return pf.getProxy(bean.getClass().getClassLoader());
    }
}
