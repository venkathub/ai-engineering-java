package com.aiengineering.chat_memory.domain.model;

/** One line of the conversation list: its id and how many messages it holds. */
public record ConversationInfo(String conversationId, int messages) {}
