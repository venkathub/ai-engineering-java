package com.aiengineering.structured_output.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The playground page is wired to the real app. No browser needed: the page and the controllers are read as text.
 * <ul>
 *   <li>every element id the script looks up exists in the HTML (a typo would otherwise be a silent runtime error, the classic UI bug);</li>
 *   <li>every endpoint the script calls is a real controller route;</li>
 *   <li>the script is valid JavaScript (checked with {@code node --check} when node is installed);</li>
 *   <li>the page sends the {@code mode} field the API expects.</li>
 * </ul>
 */
class PageWiringTest {
    private static final Path ROOT = Path.of("src/main");
    private static final String HTML = read(ROOT.resolve("resources/static/index.html"));

    private static String read(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(p.toString(), e);
        }
    }

    private static String script() {
        Matcher m = Pattern.compile("<script>(.*?)</script>", Pattern.DOTALL).matcher(HTML);
        StringBuilder all = new StringBuilder();
        while (m.find()) all.append(m.group(1)).append('\n');
        return all.toString();
    }

    private static Set<String> routes() throws IOException {
        Set<String> routes = new HashSet<>();
        try (Stream<Path> files = Files.walk(ROOT.resolve("java"))) {
            for (Path f : files.filter(p -> p.toString().endsWith("Controller.java")).toList()) {
                Matcher m = Pattern.compile("@(?:Post|Get)Mapping\\(\\s*(?:value\\s*=\\s*)?\\{?\\s*\"(/[^\"]*)\"").matcher(read(f));
                while (m.find()) routes.add(m.group(1));
            }
        }
        // shared controllers that live in other modules (engine switch, traces) are not scanned: allow them by name
        routes.addAll(List.of("/engine", "/lab/engine", "/actuator/health", "/trace"));
        return routes;
    }

    @Test
    void everyElementIdTheScriptLooksUpExistsInTheHtml() {
        Set<String> declared = new HashSet<>();
        Matcher d = Pattern.compile("\\bid=\"([A-Za-z0-9_-]+)\"").matcher(HTML);
        while (d.find()) declared.add(d.group(1));
        Set<String> missing = new HashSet<>();
        Matcher u = Pattern.compile("\\$\\('#([A-Za-z0-9_-]+)'\\)").matcher(script());
        while (u.find()) if (!declared.contains(u.group(1))) missing.add(u.group(1));
        assertThat(missing).as("ids used by the script but not present in the HTML").isEmpty();
    }

    @Test
    void everyEndpointThePageCallsIsARealRoute() throws IOException {
        Set<String> routes = routes();
        Set<String> unknown = new HashSet<>();
        // the first string argument of api('/x', ...), run(k, '/x', ...), compare('/x', ...), fetch('/x') and the streamed '/x' + '/stream'
        Matcher m = Pattern.compile("(?:api|compare|fetch)\\(\\s*'(/[a-z/-]+)'|run\\('[A-Z]', '(/[a-z/-]+)'").matcher(script());
        while (m.find()) {
            String path = m.group(1) != null ? m.group(1) : m.group(2);
            if (!routes.contains(path)) unknown.add(path);
            if (m.group(2) != null && !routes.contains(path + "/stream")) unknown.add(path + "/stream");
        }
        assertThat(unknown).as("paths the page calls that no controller serves").isEmpty();
    }

    @Test
    void theScriptIsValidJavaScript() throws Exception {
        Process which = new ProcessBuilder("node", "--version").redirectErrorStream(true).start();
        boolean haveNode = which.waitFor(10, TimeUnit.SECONDS) && which.exitValue() == 0;
        assumeTrue(haveNode, "node is not installed: skipping the JavaScript syntax check");
        Path tmp = Files.createTempFile("page", ".js");
        try {
            Files.writeString(tmp, script());
            Process p = new ProcessBuilder("node", "--check", tmp.toString()).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(p.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(p.exitValue()).as("node --check said:\n" + out).isZero();
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Test
    void theNativeControlsExistPerPanelAndNoGlobalToggleIsLeft() {
        assertThat(HTML).doesNotContain("id=\"native\"");
        assertThat(script()).contains("mode");
    }

    @Test
    void everyExtractionTabHasNativeAndStreamControlsAndACompareButton() {
        for (String id : List.of("natI", "strI", "icmp", "natT", "strT", "tcmp", "natL", "strL", "lcmp")) assertThat(HTML).contains("id=\"" + id + "\"");
        assertThat(script()).contains("/stream").contains("getReader").contains("compare(");
    }

    @org.junit.jupiter.api.Test
    void theProviderBadgeIsOnThePageAndItsEndpointIsServedByTheSharedModule() throws Exception {
        String html = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/static/index.html"));
        org.assertj.core.api.Assertions.assertThat(html).contains("id=\"prov\"").contains("/llmkit/provider-picker.js").contains("data-url=\"/provider\"");
    }

    @Test
    void everyStreamingTabCanRetryAndThePageShowsBothAttempts() {
        for (String id : List.of("iretry", "tretry", "lretry")) assertThat(HTML).contains("id=\"" + id + "\"");
        String js = script();
        assertThat(js).as("the list tab sends its own retry box, not a fixed false").contains("retry: $('#lretry').checked").doesNotContain("run('L', '/actions', {notes: t, retry: false}");
        assertThat(js).as("the stream reader knows the retry event and keeps the first attempt visible").contains("ev === 'retry'").contains("line-through").contains("d.attempts");
        assertThat(HTML).as("the old claim that a stream cannot retry is gone").doesNotContain("A stream has no retry").doesNotContain("native only, no retry");
    }
}
