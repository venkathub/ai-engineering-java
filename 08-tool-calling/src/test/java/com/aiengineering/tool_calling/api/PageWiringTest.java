package com.aiengineering.tool_calling.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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
import org.junit.jupiter.api.Test;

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
        for (String controller : List.of("ToolController", "ShopController")) {
            Matcher m = Pattern.compile("@(?:Post|Get|Delete)Mapping\\(\\s*(?:value\\s*=\\s*)?\"(/[^\"]*)\"")
                    .matcher(read(ROOT.resolve("java/com/aiengineering/tool_calling/api/" + controller + ".java")));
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
            if (!declared.contains(u.group(1))) missing.add(u.group(1));
        }
        assertThat(used).as("the pattern still matches how the page looks elements up").isGreaterThan(60);
        assertThat(missing).as("ids used by the script but not present in the HTML").isEmpty();
        assertThat(declared).as("the shared engine badge").contains("eng");
    }

    @Test
    void everyEndpointThePageCallsIsARealRouteAndEveryRouteIsOnThePage() {
        Set<String> routes = routes();
        assertThat(routes).as("both controllers were read").contains("/tools/call", "/ask/springai", "/approvals/{id}/approve", "/audit").hasSize(13);
        Set<String> called = new HashSet<>();
        Matcher fixed = Pattern.compile("(?:api|fetch)\\('(/[a-z/-]+)'").matcher(script());
        while (fixed.find()) called.add(fixed.group(1));
        assertThat(script()).as("the routes with a customer or an approval id are built from checked parts")
                .contains("api('/shop?customer=' + encodeURIComponent(customer()), {out: '#uout'}")
                .contains("api('/shop/reset?customer=' + encodeURIComponent(customer()), {out: '#uout', method: 'POST'}")
                .contains("api('/approvals/' + encodeURIComponent(a.id) + '/' + action, {out: '#pout', method: 'POST'}")
                .contains("[['Approve: run this call', 'approve'], ['Reject', 'reject']]")
                .contains("api('/approvals' + (all ? '' : '?customer=' + encodeURIComponent(customer())), {out: '#pout'}")
                .contains("api('/tools' + (style ? '?descriptions=' + encodeURIComponent(style) : ''), {out: '#dout'}");
        called.remove("/approvals/");
        called.addAll(List.of("/shop", "/shop/reset", "/approvals/{id}/approve", "/approvals/{id}/reject"));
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
        assertThat(js).as("one request shape for the loop: every field of ToolController.Ask")
                .contains("const askBody = extra => ({customer: customer(), question: $('#q').value, tools: offered(), choice: opt('#choice'), tool: $('#choice').value === 'tool' ? $('#forced').value : null,")
                .contains("parallel: $('#par').checked, maxRounds: num('#rounds'), descriptions: opt('#descr'), ...(extra || {})});")
                .contains("api('/ask', {out: '#aout', body: askBody()}")
                .contains("soft: true, body: askBody({...how, tools: READ_TOOLS, maxRounds: 1, descriptions: null})")
                .as("a forced choice can make the model call any tool on offer, so that tab offers only the ones that read")
                .contains("const READ_TOOLS = ['order_status', 'find_orders', 'find_products', 'shipping_quote'];")
                .contains("if (r.refused) { rows.push([label, 'Refused by the provider', r.refused, '0 (no model reply)']); continue; }")
                .contains("button.disabled = true;").contains("} finally { button.disabled = false; }");
        assertThat(js).as("a call by hand: the arguments go as JSON, or as the text typed when that is not JSON, so the server's check can be seen")
                .contains("body: {customer: customer(), tool: $('#ctool').value, arguments: args}");
        assertThat(js).as("the framework route and the experiment").contains("api('/ask/springai', {out: '#fout', body: {customer: customer(), question: $('#q').value}}")
                .contains("api('/experiment', {out: '#xout', body: {customer: customer()}}");
        assertThat(js).as("all tools ticked sends null, so the server offers its catalogue").contains("return boxes.every(i => i.checked) ? null : boxes.filter(i => i.checked).map(i => i.value);");
        assertThat(js).as("an empty number field sends null, so the server default applies").contains("return v === '' ? null : Number(v);");
        assertThat(js).contains("'X-Lab-Key'");
    }

    @Test
    void textFromOrdersToolsAndModelsIsNeverTurnedIntoMarkup() {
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
        assertThat(n).isGreaterThanOrEqualTo(12);
        assertThat(js).as("an OK answer without JSON is an error, not silence").contains("if (r.json == null)");
    }

    @Test
    void everyButtonThatCallsTheServerSaysWhatItCosts() {
        Matcher rows = Pattern.compile("<div class=\"btns\">(.*?)</div>").matcher(HTML);
        int withButton = 0;
        while (rows.find()) {
            if (!rows.group(1).contains("<button")) continue;
            withButton++;
            assertThat(rows.group(1)).as("a row of buttons carries a cost label").contains("class=\"cost\"");
        }
        assertThat(withButton).isGreaterThanOrEqualTo(9);
        assertThat(script()).as("the approve and reject buttons are built by the script").contains("row.append(el('span', 'cost', 'free: no model call'))");
    }

    @Test
    void theSharedEngineBadgeIsLoadedAndThePageSaysWhereTheCustomerComesFrom() {
        assertThat(HTML).contains("<script src=\"/llmkit/engine-picker.js\" data-url=\"/engine\"></script>").contains("<script src=\"/labkit/lab.js\"></script>")
                .contains("Lab.courseMap($('#map'), '08')");
        assertThat(HTML).as("the lab's shortcut is named as one").contains("signed-in user").contains("signed-in member of staff");
        assertThat(HTML).as("a forced tool choice is refused by the default model, and the page says so before the button is pressed")
                .contains("accept only auto and none").contains("ANTHROPIC_MODEL=claude-haiku-4-5");
        assertThat(HTML).doesNotContain("TODO").doesNotContain("FIXME");
    }
}
