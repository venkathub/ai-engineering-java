package com.aiengineering.embeddings.api;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The lab page is wired to the real app. No browser needed: the page and the controllers are read as text.
 * <ul>
 *   <li>every element id the script looks up exists in the HTML (a typo would otherwise be a silent runtime error);</li>
 *   <li>every endpoint the script calls is a real controller route, and every route is reachable from the page;</li>
 *   <li>the script is valid JavaScript (checked with {@code node --check} when node is installed);</li>
 *   <li>the page sends the fields the API reads, and shows text as text.</li>
 * </ul>
 * It does not click anything: how the page behaves was checked by hand in a browser.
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

    private static Set<String> routes() {
        Set<String> routes = new HashSet<>();
        for (String controller : List.of("EmbeddingController", "IndexController")) {
            Matcher m = Pattern.compile("@(?:Post|Get|Delete)Mapping\\(\\s*(?:value\\s*=\\s*)?\"(/[^\"]*)\"")
                    .matcher(read(ROOT.resolve("java/com/aiengineering/embeddings/api/" + controller + ".java")));
            while (m.find()) routes.add(m.group(1));
        }
        return routes;
    }

    @Test
    void everyElementIdTheScriptLooksUpExistsInTheHtml() {
        Set<String> declared = new HashSet<>();
        Matcher d = Pattern.compile("\\bid=\"([A-Za-z0-9_-]+)\"").matcher(HTML);
        while (d.find()) declared.add(d.group(1));
        Set<String> missing = new HashSet<>();
        int used = 0;
        Matcher u = Pattern.compile("(?:\\$|num|numbers|fill)\\('#([A-Za-z0-9_-]+)'").matcher(script());
        while (u.find()) {
            used++;
            if (!declared.contains(u.group(1))) missing.add(u.group(1));
        }
        assertThat(used).as("the pattern still matches how the page looks elements up").isGreaterThan(40);
        assertThat(missing).as("ids used by the script but not present in the HTML").isEmpty();
    }

    @Test
    void everyEndpointThePageCallsIsARealRouteAndEveryRouteIsOnThePage() {
        Set<String> routes = routes();
        assertThat(routes).as("both controllers were read").contains("/vector", "/index/{name}/search", "/cache").hasSize(13);
        Set<String> called = new HashSet<>();
        Matcher fixed = Pattern.compile("(?:api|fetch)\\('(/[a-z/]+)'").matcher(script());
        while (fixed.find()) called.add(fixed.group(1));
        Matcher perIndex = Pattern.compile("idx\\('(/[a-z]*|)'\\)").matcher(script());   // idx('/search') -> /index/{name}/search
        while (perIndex.find()) called.add("/index/{name}" + perIndex.group(1));
        called.remove("/actuator/health");
        assertThat(called).as("paths the page calls, against the routes the controllers serve").isEqualTo(routes);
    }

    @Test
    void theScriptIsValidJavaScript() throws Exception {
        boolean haveNode;
        try {
            Process which = new ProcessBuilder("node", "--version").redirectErrorStream(true).start();
            haveNode = which.waitFor(10, TimeUnit.SECONDS) && which.exitValue() == 0;
        } catch (IOException notInstalled) {
            haveNode = false;
        }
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
    void theRequestBodiesCarryTheFieldsTheApiReads() {
        String js = script();
        assertThat(js).contains("{out: '#vout', body: {text: $('#vtext').value, model: model(), dimensions: num('#vdim'), cache: $('#vcache').checked}");
        assertThat(js).contains("{out: '#cout', body: {a: $('#ca').value, b: $('#cb').value, model: model()}");
        assertThat(js).contains("{out: '#rout', body: {query: question(), texts: lines(), measure: $('#measure').value, model: model()}");
        assertThat(js).contains("{out: '#gout', body: {texts: lines(), threshold: num('#thr'), model: model()}");
        assertThat(js).contains("{out: '#dout', body: {query: question(), texts: lines(), sizes: numbers('#sizes'), model: model()}");
        assertThat(js).contains("{out: '#iout', body: {texts: lines(), model: model(), dimensions: num('#idim')}");
        assertThat(js).contains("{out: '#iout', body: {query: question(), topK: num('#topk'), minScore: num('#mins')}");
        assertThat(js).contains("{out: '#mout', body: {a: numbers('#ha'), b: numbers('#hb')}");
        for (String measure : List.of("cosine", "dot", "euclidean")) assertThat(HTML).contains("<option value=\"" + measure + "\"");
        assertThat(js).contains("'X-Lab-Key'").contains("method: 'DELETE'");
    }

    @Test
    void aFailedOrEmptyAnswerNeverLeavesAnOlderResultOnScreen() {
        String js = script();
        assertThat(js).as("the output box is emptied when a call starts").contains("if (o.out) fill(o.out);");
        Matcher calls = Pattern.compile("await api\\(([^\\n]*)").matcher(js);
        int n = 0;
        while (calls.find()) {
            n++;
            assertThat(calls.group(1)).as("every button names the box it fills").contains("out: '#");
        }
        assertThat(n).isGreaterThanOrEqualTo(14);
        assertThat(js).as("an OK answer without JSON is an error, not silence").contains("if (r.json == null)");
        assertThat(js).as("a missing trace is not reported as a free call").contains("if (!t) ins.empty('The trace of this call could not be loaded.");
    }

    @Test
    void textIsNeverInsertedAsHtmlAndTheIndexNameIsEncoded() {
        String js = script();
        assertThat(js).as("texts are shown with textContent, so they cannot inject markup").doesNotContain("innerHTML").doesNotContain("document.write").doesNotContain("insertAdjacentHTML");
        assertThat(js).contains("encodeURIComponent($('#iname').value.trim())");
    }

    @Test
    void thePageIsThisModulesAndHasNoChatEnginePicker() {
        assertThat(HTML).contains("Lab.courseMap($('#map'), '05')").contains("/labkit/lab.js").contains("/labkit/lab.css");
        assertThat(HTML).as("this module calls no chat model, so the engine and provider pickers do not apply").doesNotContain("/llmkit/");
    }
}
