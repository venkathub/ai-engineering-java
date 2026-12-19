package com.aiengineering.providers;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The single list of LLM providers this lab knows about.
 * <ul>
 *   <li><b>What</b>: for each provider: the id used in traces ({@code gen_ai.system}), the name people read, the vendor SDK that
 *       serves it, and the prefix of its API keys.</li>
 *   <li><b>Why</b>: the API journal (display names, SDK label), the secret scrubbers (key formats) and the page all need the same facts.
 *       Before this class each kept its own copy, so a new provider meant editing five files and forgetting one leaked a key.</li>
 *   <li><b>How to add a provider</b>: add one {@link ProviderSpec} line to {@link #BUILT_IN}. Everything that prints a provider name or
 *       scrubs a key reads it from here. (Its models and base URL are configuration, see {@code lab.gateways} in module 01.)</li>
 *   <li><b>Unknown ids</b> are handled: they print as their raw id, and the generic {@code sk-} key shape is always scrubbed.</li>
 * </ul>
 */
public final class ProviderCatalog {
    private ProviderCatalog() {}

    /** @param sdkLabel the vendor's own SDK when the "official SDK" engine serves this provider (the OpenAI SDK also serves OpenAI-compatible gateways)
     *  @param sessionHeader a request header the provider requires with a per-conversation id (OpenCode: x-opencode-session), or null */
    public record ProviderSpec(String id, String displayName, String sdkLabel, String keyPrefix, String sessionHeader) {
        public ProviderSpec(String id, String displayName, String sdkLabel, String keyPrefix) { this(id, displayName, sdkLabel, keyPrefix, null); }
    }

    public static final List<ProviderSpec> BUILT_IN = List.of(
            new ProviderSpec("anthropic", "Claude", "Anthropic SDK", "sk-ant-"),
            new ProviderSpec("openai", "OpenAI", "OpenAI SDK", "sk-"),
            new ProviderSpec("opencode", "OpenCode", "OpenAI SDK", "oc_sk_", "x-opencode-session"),
            new ProviderSpec("aicredits", "AICredits", "OpenAI SDK", "sk-"));

    private static final Map<String, ProviderSpec> BY_ID = index();

    private static Map<String, ProviderSpec> index() {
        Map<String, ProviderSpec> m = new LinkedHashMap<>();
        for (ProviderSpec p : BUILT_IN) m.put(p.id(), p);
        return m;
    }

    public static ProviderSpec find(String id) {
        return id == null ? null : BY_ID.get(id.toLowerCase(Locale.ROOT));
    }

    /** The name people read ("Claude" for anthropic); an unknown id comes back as it is, cut to 20 characters. */
    public static String displayName(String id) {
        ProviderSpec p = find(id);
        if (p != null) return p.displayName();
        return id == null ? "Model" : id.length() > 20 ? id.substring(0, 20) : id;
    }

    /** "Anthropic SDK" / "OpenAI SDK": the vendor SDK that serves this provider. Unknown providers are assumed OpenAI-compatible. */
    public static String sdkLabel(String id) {
        ProviderSpec p = find(id);
        return p == null ? "OpenAI SDK" : p.sdkLabel();
    }

    /** Every key prefix we know, plus the generic {@code sk-}; longest first so the specific prefix wins. */
    public static List<String> keyPrefixes() {
        Set<String> s = new LinkedHashSet<>();
        for (ProviderSpec p : BUILT_IN) s.add(p.keyPrefix());
        s.add("sk-");
        return s.stream().sorted((a, b) -> b.length() - a.length()).toList();
    }

    /**
     * A regex that matches anything shaped like an API key of a known provider.
     * @param minTail how many key characters must follow the prefix (short tails avoid hiding ordinary words such as "sk-" alone)
     * @param tailChars the regex character class body for the tail, for example {@code A-Za-z0-9_\-}
     */
    public static Pattern keyPattern(int minTail, String tailChars) {
        StringBuilder b = new StringBuilder();
        for (String p : keyPrefixes()) {
            if (b.length() > 0) b.append('|');
            b.append(Pattern.quote(p)).append('[').append(tailChars).append("]{").append(minTail).append(",}");
        }
        return Pattern.compile(b.toString());
    }
}
