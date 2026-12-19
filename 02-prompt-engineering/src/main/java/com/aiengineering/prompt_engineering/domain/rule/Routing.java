package com.aiengineering.prompt_engineering.domain.rule;

/**
 * A/B routing of prompt versions.
 * <ul>
 *   <li><b>What</b>: decides whether a caller sees the active version or the challenger.</li>
 *   <li><b>Why by key, not random</b>: the same user must always get the same version, otherwise their experience flips
 *       between requests and you cannot compare the two versions fairly.</li>
 *   <li><b>How</b>: a stable hash of the key picks one of 100 buckets; buckets below {@code percent} get the challenger.
 *       No key means no test: the active version is used.</li>
 * </ul>
 */
public final class Routing {
    private Routing() {}

    public static int bucket(String key) {
        return Math.floorMod(key.hashCode(), 100);   // String.hashCode is specified, so it is the same on every JVM
    }

    public static boolean useChallenger(String key, int percent) {
        if (key == null || percent <= 0) return false;
        if (percent >= 100) return true;
        return bucket(key) < percent;
    }
}
