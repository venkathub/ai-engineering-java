/**
 * <b>Shared lab guards</b>: {@code LabAccessFilter} (optional access key + per-client rate limit), {@code ApiExceptionHandler} (one place that maps
 * failures to 400 / 502), {@code RateLimiter} and {@code Redact} (strips anything key-shaped from error text).
 * Used by modules 01 to 03 now and by every later module that calls a paid model.
 */
package com.aiengineering.labguards;
