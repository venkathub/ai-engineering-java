package com.aiengineering.rag_advanced.api;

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
        for (String controller : List.of("DocumentController", "RagController")) {
            Matcher m = Pattern.compile("@(?:Post|Get|Delete)Mapping\\(\\s*(?:value\\s*=\\s*)?\"(/[^\"]*)\"")
                    .matcher(read(ROOT.resolve("java/com/aiengineering/rag_advanced/api/" + controller + ".java")));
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
        Matcher u = Pattern.compile("'#([A-Za-z][A-Za-z0-9_-]*)'").matcher(script());
        while (u.find()) {
            used++;
            String id = u.group(1);
            if (id.equals("tout")) continue;   // completed to #tout1 and #tout2
            if (!declared.contains(id)) missing.add(id);
        }
        assertThat(used).as("the pattern still matches how the page looks elements up").isGreaterThan(80);
        assertThat(missing).as("ids used by the script but not present in the HTML").isEmpty();
        assertThat(declared).as("the two tenant columns and the shared engine and provider badges").contains("tout1", "tout2", "eng", "prov");
    }

    @Test
    void everyEndpointThePageCallsIsARealRouteAndEveryRouteIsOnThePage() {
        Set<String> routes = routes();
        assertThat(routes).as("both controllers were read").contains("/documents/{source}", "/ask/springai", "/chunks/preview", "/scoreboard").hasSize(12);
        Set<String> called = new HashSet<>();
        Matcher fixed = Pattern.compile("(?:api|fetch)\\('(/[a-z/-]+)'").matcher(script());
        while (fixed.find()) called.add(fixed.group(1));
        assertThat(script()).as("the per-document routes are built from the source name and always carry the tenant")
                .contains("const tq = () => '?tenant=' + encodeURIComponent(tenant());")
                .contains("const doc = () => '/documents/' + encodeURIComponent($('#src').value.trim()) + tq();")
                .contains("api(doc(), {out: '#dout'}").contains("api(doc(), {out: '#dout', method: 'DELETE'}").contains("api('/documents' + tq(), {out: '#dout'}");
        called.add("/documents/{source}");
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
    void thePageSendsTheFieldsTheApiReads() {
        String js = script();
        assertThat(js).as("one request shape for search, ask, compare and the tenants demo: every field of RagController.Query")
                .contains("const query = extra => ({tenant: tenant(), question: $('#q').value, history: earlier(), source: opt('#fsrc'), mode: opt('#mode'), rewrite: $('#rw').checked,")
                .contains("expand: num('#expand'), rerank: $('#rr').checked, topK: num('#topk'), threshold: num('#thr'), ...(extra || {})});")
                .contains("api('/search', {out: '#sout', body: query()}").contains("api('/ask', {out: '#aout', body: query()}").contains("api('/compare', {out: '#mout', body: query()}")
                .contains("body: query({tenant: tenants[i]})");
        assertThat(js).as("the advisor gets the fields it reads").contains("api('/ask/springai', {out: '#fout', body}");
        assertThat(js).as("a text document, with its owner and how to cut it")
                .contains("body: {tenant: tenant(), source: $('#src').value.trim(), text: $('#text').value, ...chunking('#strat', '#csize', '#cover', '#cchild')}")
                .contains("const chunking = (strat, size, over, child) => ({strategy: opt(strat), chunkSize: num(size), overlap: num(over), childSize: num(child)});");
        assertThat(js).as("the steps on their own").contains("body: {question: $('#q').value, history: earlier()}").contains("body: {question: $('#q').value, count: num('#ecount')}");
        assertThat(js).as("the scoreboard, with and without the model").contains("body: withModel ? {withModel: true} : {}");
        assertThat(js).as("an empty number field sends null, so the server default applies").contains("return v === '' ? null : Number(v);");
        assertThat(js).contains("'X-Lab-Key'").contains("method: 'DELETE'").contains("api('/documents/sample', {out: '#dout', method: 'POST'");
    }

    @Test
    void textFromDocumentsAndModelsIsNeverTurnedIntoMarkup() {
        String js = script();
        assertThat(js).doesNotContain("innerHTML").doesNotContain("insertAdjacentHTML").doesNotContain("document.write").doesNotContain("outerHTML").doesNotContain("eval(");
        assertThat(js).as("boxes are filled with nodes built from text").contains("box.replaceChildren(...nodes)").contains("e.textContent = text");
    }

    @Test
    void aFailedOrEmptyAnswerNeverLeavesAnOlderResultOnScreen() {
        String js = script();
        assertThat(js).as("the output box is emptied when a call starts").contains("if (o.out) fill(o.out);");
        Matcher calls = Pattern.compile("await api\\(([^\\n]*)").matcher(js);
        int n = 0;
        while (calls.find()) {
            n++;
            assertThat(calls.group(1)).as("every button names the box it fills").containsPattern("^[^{]*\\{out[:,]");
        }
        assertThat(n).isGreaterThanOrEqualTo(15);
        assertThat(js).as("an OK answer without JSON is an error, not silence").contains("if (r.json == null)");
    }

    @Test
    void theSharedEngineBadgeIsLoadedFromTheEnginesLibraryAndThePageSaysWhereTheTenantComesFrom() {
        assertThat(HTML).contains("<script src=\"/llmkit/engine-picker.js\" data-url=\"/engine\"></script>").contains("<script src=\"/labkit/lab.js\"></script>")
                .contains("Lab.courseMap($('#map'), '07')");
        assertThat(HTML).as("the lab's shortcut is named as one").contains("signed-in user");
        assertThat(HTML).doesNotContain("TODO").doesNotContain("FIXME");
    }
}
