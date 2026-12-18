package com.aiengineering.sample;

import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Flux;

/** Tiny stand-ins for a learner's controller, service and adapter. They live OUTSIDE the library package on purpose. */
public final class SampleBeans {
    private SampleBeans() {}

    public interface Port { String call(String text); }

    public static class Adapter implements Port {
        @Override public String call(String text) { return text.toUpperCase(); }
        public void boom() { throw new IllegalStateException("provider down\nsecond line"); }
    }

    public static class Service {
        private final Port port;
        public Service(Port port) { this.port = port; }
        public String ask(String q, int times) { return port.call(q).repeat(times); }
        public String twice(String q) { return ask(q, 1) + ask(q, 1); }
        public Flux<String> stream(String q) { return Flux.just(q); }
        public String selfCall(String q) { return inner(q); }
        private String inner(String q) { return q; }
    }

    public static final class FinalService { public String hi() { return "hi"; } }

    @Configuration
    public static class Config { public String x() { return "x"; } }

    public record Rec(String a) {}
}
