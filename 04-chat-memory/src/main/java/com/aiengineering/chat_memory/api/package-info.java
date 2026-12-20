/**
 * <b>API</b>: the HTTP edge. {@code ConversationController} translates JSON to {@code ChatService} calls. The access key, the rate limit and
 * the error mapping (400 for bad input, 502 for an upstream failure) come from {@code 00-lab-guards}.
 */
package com.aiengineering.chat_memory.api;
