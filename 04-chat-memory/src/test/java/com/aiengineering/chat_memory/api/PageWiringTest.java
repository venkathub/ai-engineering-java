package com.aiengineering.chat_memory.api;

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
 * The lab page is wired to the real app. No browser needed: the page and the controller are read as text.
 * <ul>
 *   <li>every element id the script looks up exists in the HTML (a typo would otherwise be a silent runtime error);</li>
 *   <li>every endpoint the script calls is a real controller route;</li>
 *   <li>the script is valid JavaScript (checked with {@code node --check} when node is installed);</li>
 *   <li>the page sends the fields and the user header the API expects.</li>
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
        Matcher m = Pattern.compile("@(?:Post|Get|Delete)Mapping\\(\\s*(?:value\\s*=\\s*)?\"(/[^\"]*)\"")
                .matcher(read(ROOT.resolve("java/com/aiengineering/chat_memory/api/ConversationController.java")));
        while (m.find()) routes.add(m.group(1));
        return routes;
    }

    @Test
    void everyElementIdTheScriptLooksUpExistsInTheHtml() {
        Set<String> declared = new HashSet<>();
        Matcher d = Pattern.compile("\\bid=\"([A-Za-z0-9_-]+)\"").matcher(HTML);
        while (d.find()) declared.add(d.group(1));
        Set<String> missing = new HashSet<>();
        Matcher u = Pattern.compile("\\$\\('#([A-Za-z0-9_-]+)'\\)|num\\('#([A-Za-z0-9_-]+)'\\)").matcher(script());
        while (u.find()) {
            String id = u.group(1) != null ? u.group(1) : u.group(2);
            if (!declared.contains(id)) missing.add(id);
        }
        assertThat(missing).as("ids used by the script but not present in the HTML").isEmpty();
    }

    @Test
    void everyEndpointThePageCallsIsARealRoute() {
        Set<String> routes = routes();
        assertThat(routes).as("the controller was read").contains("/conversations/{id}/messages", "/conversations/{id}", "/memory");
        Set<String> unknown = new HashSet<>();
        Matcher perConversation = Pattern.compile("conv\\('(/[a-z/]*|)'\\)").matcher(script());   // conv('/preview') -> /conversations/{id}/preview
        int calls = 0;
        while (perConversation.find()) {
            calls++;
            if (!routes.contains("/conversations/{id}" + perConversation.group(1))) unknown.add("/conversations/{id}" + perConversation.group(1));
        }
        Matcher fixed = Pattern.compile("api\\('(/[a-z/]+)'").matcher(script());
        while (fixed.find()) {
            calls++;
            if (!routes.contains(fixed.group(1))) unknown.add(fixed.group(1));
        }
        assertThat(calls).as("the patterns above still match how the page builds its urls").isGreaterThanOrEqualTo(8);
        assertThat(unknown).as("paths the page calls that no controller serves").isEmpty();
    }

    @Test
    void everyRouteThatCostsNothingOrSomethingIsReachableFromThePage() {
        String js = script();
        for (String suffix : List.of("'/messages'", "'/messages/stream'", "'/preview'", "'/compare'", "''")) assertThat(js).contains("conv(" + suffix + ")");
        assertThat(js).contains("api('/conversations'").contains("api('/memory'").contains("method: 'DELETE'");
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
    void theTurnBodyCarriesEveryFieldTheApiReadsAndTheUserTravelsAsAHeader() {
        String js = script();
        assertThat(js).contains("{message, memory: $('#mem').checked, strategy: $('#strat').value, window: num('#win'), budget: num('#bud')}");
        assertThat(js).contains("'X-User-Id'").contains("'X-Lab-Key'");
        for (String strategy : List.of("window", "tokens", "summary", "springai")) assertThat(HTML).contains("<option value=\"" + strategy + "\"");
    }

    @Test
    void theStreamReaderHandlesAllThreeEventsAndTheTextIsNeverInsertedAsHtml() {
        String js = script();
        assertThat(js).contains("ev === 'delta'").contains("ev === 'result'").contains("ev === 'problem'").contains("getReader");
        assertThat(js).as("model and user text is shown with textContent, so it cannot inject markup").doesNotContain("innerHTML").doesNotContain("document.write");
    }

    @Test
    void theSharedEngineAndProviderBadgesAreOnThePage() {
        assertThat(HTML).contains("id=\"eng\"").contains("id=\"prov\"").contains("/llmkit/engine-picker.js").contains("/llmkit/provider-picker.js").contains("Lab.courseMap($('#map'), '04')");
    }
}
