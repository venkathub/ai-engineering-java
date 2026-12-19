package com.aiengineering.trace;

import com.aiengineering.sample.SampleBeans;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.aop.framework.ProxyFactory;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** The tracer must record WHO ran (class, method, nesting) without ever recording values, and without changing behaviour. */
class CodeTracerTest {

    private final TraceStore store = new TraceStore();
    private final CodeTracer tracer = new CodeTracer(() -> store);

    @BeforeEach
    void start() { store.begin("t1", "GET", "/x"); }

    @AfterEach
    void clear() { MDC.clear(); }

    private <T> T wrap(T bean) {
        ProxyFactory pf = new ProxyFactory(bean);
        pf.setProxyTargetClass(true);
        pf.addAdvice(tracer);
        @SuppressWarnings("unchecked") T proxy = (T) pf.getProxy(bean.getClass().getClassLoader());
        return proxy;
    }

    private List<TraceStore.FrameDto> frames() { return store.get("t1").toDto().calls(); }

    @Test
    void recordsClassMethodParameterTypesAndNestingAcrossBeans() {
        MDC.put("traceId", "t1");
        var service = new SampleBeans.Service(wrap(new SampleBeans.Adapter()));
        var proxy = wrap(service);

        assertThat(proxy.ask("ab", 2)).isEqualTo("ABAB");   // behaviour unchanged

        var f = frames();
        assertThat(f).hasSize(2);
        assertThat(f.get(0).type()).isEqualTo("com.aiengineering.sample.SampleBeans$Service");
        assertThat(f.get(0).method()).isEqualTo("ask(String,int)");
        assertThat(f.get(0).depth()).isZero();
        assertThat(f.get(1).type()).isEqualTo("com.aiengineering.sample.SampleBeans$Adapter");
        assertThat(f.get(1).method()).isEqualTo("call(String)");
        assertThat(f.get(1).depth()).as("called from inside ask, so one level deeper").isEqualTo(1);
        assertThat(f.get(0).durationMs()).isGreaterThanOrEqualTo(f.get(1).durationMs());
        assertThat(f.toString()).as("values must never be recorded").doesNotContain("ab", "AB");
    }

    @Test
    void siblingsAreBothAtTheSameDepthAndDepthComesBackAfterEachCall() {
        MDC.put("traceId", "t1");
        var proxy = wrap(new SampleBeans.Service(wrap(new SampleBeans.Adapter())));
        proxy.twice("a");
        assertThat(frames()).extracting(TraceStore.FrameDto::depth).containsExactly(0, 1, 1);   // twice() calls itself directly, so ask() is not seen (see next test)
    }

    @Test
    void aCallToThisInsideTheSameObjectBypassesTheProxyAndIsNotSeen() {
        MDC.put("traceId", "t1");
        wrap(new SampleBeans.Service(new SampleBeans.Adapter())).selfCall("x");
        assertThat(frames()).extracting(TraceStore.FrameDto::method).containsExactly("selfCall(String)");
    }

    @Test
    void aFailureIsRecordedOnTheFrameAndStillThrownUnchanged() {
        MDC.put("traceId", "t1");
        var adapter = wrap(new SampleBeans.Adapter());
        assertThatThrownBy(adapter::boom).isInstanceOf(IllegalStateException.class).hasMessageContaining("provider down");
        assertThat(frames().get(0).error()).isEqualTo("IllegalStateException: provider down second line");   // one line
        assertThat(frames().get(0).durationMs()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void depthIsRestoredEvenAfterAFailure() {
        MDC.put("traceId", "t1");
        var adapter = wrap(new SampleBeans.Adapter());
        assertThatThrownBy(adapter::boom).isInstanceOf(IllegalStateException.class);
        adapter.call("x");
        assertThat(frames()).extracting(TraceStore.FrameDto::depth).containsExactly(0, 0);
    }

    @Test
    void nothingIsRecordedOutsideATracedRequestAndBehaviourIsUnchanged() {
        var proxy = wrap(new SampleBeans.Adapter());   // no trace id in the MDC
        assertThat(proxy.call("a")).isEqualTo("A");
        assertThat(frames()).isEmpty();
        MDC.put("traceId", "unknown-trace");
        assertThat(proxy.call("a")).isEqualTo("A");
        assertThat(frames()).isEmpty();
    }

    @Test
    void objectMethodsAreNotRecorded() {
        MDC.put("traceId", "t1");
        var proxy = wrap(new SampleBeans.Adapter());
        proxy.toString(); proxy.hashCode(); proxy.equals(proxy);
        assertThat(frames()).isEmpty();
    }

    @Test
    void aMethodReturningAStreamIsMarked() {
        MDC.put("traceId", "t1");
        wrap(new SampleBeans.Service(new SampleBeans.Adapter())).stream("q");
        assertThat(frames().get(0).returnedStream()).isTrue();
        assertThat(CodeTracer.isStream(String.class)).isFalse();
    }

    @Test
    void theNumberOfRecordedCallsPerRequestIsCapped() {
        MDC.put("traceId", "t1");
        var proxy = wrap(new SampleBeans.Adapter());
        for (int i = 0; i < TraceStore.MAX_FRAMES + 50; i++) proxy.call("x");
        assertThat(frames()).hasSize(TraceStore.MAX_FRAMES);
    }

    @Test
    void signatureShowsAtMostFourParameterTypes() throws Exception {
        assertThat(CodeTracer.signature(SampleBeans.Service.class.getMethod("ask", String.class, int.class))).isEqualTo("ask(String,int)");
        assertThat(CodeTracer.signature(String.class.getMethod("replace", CharSequence.class, CharSequence.class))).isEqualTo("replace(CharSequence,CharSequence)");
    }

    @Test
    void aHandWrittenRecordIsNestedUnderTheBeanThatCalledItAndNeverChangesTheResult() throws Throwable {
        MDC.put("traceId", "t1");
        var recorder = new CallRecorder(() -> store);
        Object r = recorder.record("com.x.Outer", "outer()", String.class,
                () -> recorder.record("com.x.Inner", "inner(String)", String.class, () -> "ok"));
        assertThat(r).isEqualTo("ok");
        assertThat(frames()).extracting(TraceStore.FrameDto::method, TraceStore.FrameDto::depth).containsExactly(
                tuple("outer()", 0), tuple("inner(String)", 1));
    }

    @Test
    void aHandWrittenRecordRunsTheCodeWithoutATraceAndRethrowsFailuresUnchanged() {
        var recorder = new CallRecorder(() -> store);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> recorder.record("t", "m()", String.class, () -> "x"))).isNull();
        MDC.put("traceId", "t1");
        var boom = new IllegalStateException("boom");
        assertThatThrownBy(() -> recorder.record("t", "m()", String.class, () -> { throw boom; })).isSameAs(boom);
        assertThat(frames()).singleElement().extracting(TraceStore.FrameDto::error).asString().contains("IllegalStateException: boom");
    }
}
