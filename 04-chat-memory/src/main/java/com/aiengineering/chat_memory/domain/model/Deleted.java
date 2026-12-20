package com.aiengineering.chat_memory.domain.model;

/** The result of forgetting a conversation. {@code deletedMessages} is 0 when there was nothing to delete: deleting twice is not an error. */
public record Deleted(String conversationId, String user, int deletedMessages) {}
