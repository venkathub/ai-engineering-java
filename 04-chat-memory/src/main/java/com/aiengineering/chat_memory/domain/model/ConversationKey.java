package com.aiengineering.chat_memory.domain.model;

import java.util.regex.Pattern;

/**
 * Identifies one conversation: WHOSE it is and WHICH one.
 * <ul>
 *   <li><b>Why two parts</b>: history is looked up by this key only. With the user inside the key, another user who guesses the same id gets
 *       their own empty conversation, never yours. Isolation is a property of the key, not a check someone can forget.</li>
 *   <li><b>Which characters</b>: letters, digits, dot, underscore and hyphen, 1 to 64. That keeps ids safe in a URL, a log line and a SQL
 *       parameter. In production use an opaque random id (a UUID), never a counter someone can guess.</li>
 * </ul>
 */
public record ConversationKey(String user, String id) {
    public static final String ANONYMOUS = "anonymous";
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    public ConversationKey {
        if (user == null || !SAFE.matcher(user).matches()) throw new IllegalArgumentException("User id must be 1 to 64 characters: letters, digits, dot, underscore or hyphen.");
        if (id == null || !SAFE.matcher(id).matches()) throw new IllegalArgumentException("Conversation id must be 1 to 64 characters: letters, digits, dot, underscore or hyphen.");
    }

    /** A missing or blank user means the shared lab user. */
    public static ConversationKey of(String user, String id) {
        return new ConversationKey(user == null || user.isBlank() ? ANONYMOUS : user.trim(), id);
    }
}
