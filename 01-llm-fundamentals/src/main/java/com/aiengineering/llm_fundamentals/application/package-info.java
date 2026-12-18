/**
 * <b>Application</b>: one service per use case (chat, tokens, sampling, conversation, provider comparison, model info).
 * Services validate input, orchestrate the ports from {@code domain.port} and return domain records.
 * They know nothing about HTTP or any provider SDK, so they can be tested with plain fake ports.
 */
package com.aiengineering.llm_fundamentals.application;
