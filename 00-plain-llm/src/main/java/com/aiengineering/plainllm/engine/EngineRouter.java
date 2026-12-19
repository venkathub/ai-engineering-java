package com.aiengineering.plainllm.engine;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;

/**
 * One object that implements a port by forwarding every call to whichever engine is selected at that moment.
 * <b>How</b>: a JDK dynamic proxy, so ONE class routes any port (chat, template renderer, schema provider, ...) with no per-port boilerplate.
 * The caller holds the router for good; the choice is made per call, so switching engines needs no restart and no re-wiring.
 * <p><b>Observing</b>: a JDK proxy is not a Spring bean, so bean-level tracing cannot see it. An app may install ONE {@link Observer}
 * ({@link #observeWith}) that is told about every routed call (which port, which method, which engine took it). Without one, nothing changes.
 */
public final class EngineRouter {
    private EngineRouter() {}

    /** The routed call itself; run it exactly once. */
    @FunctionalInterface
    public interface Proceed {
        Object run() throws Throwable;
    }

    /** Wraps every routed call, so a tracer can time it. {@code call} reads like {@code OpenAiChat.call(String,Double,Double) -> springai}. */
    @FunctionalInterface
    public interface Observer {
        Object around(String type, String call, Class<?> returnType, Proceed next) throws Throwable;
    }

    private static volatile Observer observer;

    /** Installs (or, with null, removes) the observer for every router in this JVM. Read on each call, so routers built earlier are covered. */
    public static void observeWith(Observer o) { observer = o; }

    @SuppressWarnings("unchecked")
    public static <T> T route(Class<T> port, EngineSwitch engines, Map<String, ? extends T> implementations) {
        for (String name : implementations.keySet()) {
            if (!engines.available().contains(name)) throw new IllegalArgumentException("Engine not in the switch: " + name);
        }
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return objectMethod(port, engines, proxy, method, args);
            T target = implementations.get(engines.current());
            if (target == null) throw new IllegalStateException("No " + port.getSimpleName() + " implementation for engine '" + engines.current() + "'.");
            Proceed next = () -> {
                try {
                    method.trySetAccessible();      // ports declared in non-public types (e.g. test fakes) are still callable
                    return method.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();       // callers see the adapter's own exception, not a reflection wrapper
                }
            };
            Observer o = observer;
            return o == null ? next.run()
                    : o.around(EngineRouter.class.getName(), port.getSimpleName() + "." + signature(method) + " -> " + engines.current(), method.getReturnType(), next);
        };
        return (T) Proxy.newProxyInstance(port.getClassLoader(), new Class<?>[]{port}, handler);
    }

    private static Object objectMethod(Class<?> port, EngineSwitch engines, Object proxy, Method m, Object[] args) {
        return switch (m.getName()) {
            case "toString" -> "EngineRouter[" + port.getSimpleName() + " -> " + engines.current() + "]";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> throw new UnsupportedOperationException(m.getName());
        };
    }

    private static String signature(Method m) {
        StringBuilder b = new StringBuilder(m.getName()).append('(');
        Class<?>[] p = m.getParameterTypes();
        for (int i = 0; i < p.length; i++) b.append(i == 0 ? "" : ",").append(p[i].getSimpleName());
        return b.append(')').toString();
    }
}
