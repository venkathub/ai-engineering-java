/**
 * <b>API</b>: the HTTP edge. Controllers translate requests into service calls and results into JSON/SSE; they hold no
 * business rules and never touch a provider SDK. {@code ApiExceptionHandler} maps errors to status codes in one place.
 */
package com.aiengineering.llm_fundamentals.api;
