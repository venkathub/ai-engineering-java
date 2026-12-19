package com.aiengineering.prompt_engineering.domain.model;

/**
 * The same untrusted text summarized twice: with and without delimiters. Shows WHAT was sent, because that is the lesson.
 *
 * @param fenced true when the text was wrapped in {@code <text>} tags (and a closing tag inside it neutralised)
 */
public record DelimiterResult(boolean fenced, String prompt, String answer, Usage usage) {}
