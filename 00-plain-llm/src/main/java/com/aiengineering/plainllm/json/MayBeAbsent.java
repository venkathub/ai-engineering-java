package com.aiengineering.plainllm.json;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a NESTED RECORD component as optional in a strict (provider-native) schema: the model may answer {@code null} instead of an object, for
 * "the text names no address". Without it a nested record is a required object, so the model would have to invent one.
 * Scalars, enums and lists are already nullable in the strict form, so this only matters on record-typed components.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.RECORD_COMPONENT, ElementType.FIELD, ElementType.PARAMETER})
public @interface MayBeAbsent {}
