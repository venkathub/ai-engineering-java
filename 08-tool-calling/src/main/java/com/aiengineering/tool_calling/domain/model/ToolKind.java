package com.aiengineering.tool_calling.domain.model;

/** What a tool can do to the world. A read can be repeated safely; a write changes something and is where the safety rules apply. */
public enum ToolKind { READ, WRITE }
