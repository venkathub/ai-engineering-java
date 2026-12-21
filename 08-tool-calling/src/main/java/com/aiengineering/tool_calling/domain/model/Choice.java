package com.aiengineering.tool_calling.domain.model;

/** How free the model is to use tools: {@code auto}, {@code any} (must call one), {@code tool} (must call {@code name}), {@code none} (text only). */
public record Choice(String mode, String name) {
    public static final Choice AUTO = new Choice("auto", null);
}
