package com.aiengineering.trace;

import com.aiengineering.sample.SampleBeans;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Which beans get wrapped. The rule of thumb: your own app classes yes; this library, Spring, final and config classes no. */
class CodeTraceBeanPostProcessorTest {

    private final TraceStore store = new TraceStore();

    private CodeTraceBeanPostProcessor bpp(List<String> packages, boolean active) { return new CodeTraceBeanPostProcessor(() -> store, packages, active); }

    @Test
    void wrapsYourBeansAndTheWrapperStillBehavesLikeTheBean() {
        Object out = bpp(List.of("com.aiengineering"), true).postProcessAfterInitialization(new SampleBeans.Adapter(), "adapter");
        assertThat(AopUtils.isAopProxy(out)).isTrue();
        assertThat(out).isInstanceOf(SampleBeans.Adapter.class);   // injectable by class
        assertThat(((SampleBeans.Adapter) out).call("a")).isEqualTo("A");
    }

    @Test
    void leavesAloneFinalClassesRecordsConfigurationsAndTheLibraryItself() {
        var p = bpp(List.of("com.aiengineering"), true);
        for (Object o : new Object[]{new SampleBeans.FinalService(), new SampleBeans.Rec("a"), new SampleBeans.Config(), new TraceStore(), "a string", new Object()}) {
            assertThat(p.postProcessAfterInitialization(o, "b")).as(o.getClass().getName()).isSameAs(o);
        }
    }

    @Test
    void leavesAlonePackagesThatAreNotListedAndEverythingWhenSwitchedOff() {
        var adapter = new SampleBeans.Adapter();
        assertThat(bpp(List.of("org.example"), true).postProcessAfterInitialization(adapter, "a")).isSameAs(adapter);
        assertThat(bpp(List.of("com.aiengineering"), false).postProcessAfterInitialization(adapter, "a")).isSameAs(adapter);
    }

    @Test
    void doesNotWrapSomethingAlreadyWrapped() {
        var p = bpp(List.of("com.aiengineering"), true);
        Object once = p.postProcessAfterInitialization(new SampleBeans.Adapter(), "a");
        assertThat(p.postProcessAfterInitialization(once, "a")).isSameAs(once);
    }

    @Test
    void aPackageListEntryMatchesWholePackageNamesOnly() {
        var adapter = new SampleBeans.Adapter();
        assertThat(bpp(List.of("com.aiengineering.sam"), true).postProcessAfterInitialization(adapter, "a")).as("a prefix of a name is not a package").isSameAs(adapter);
    }
}
