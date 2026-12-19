/**
 * <b>Application</b>: one service per use case. {@code ValidatingExtractor} is the shared validate-then-retry loop.
 * Depends on the domain ports only: no Spring AI, no HTTP types.
 */
package com.aiengineering.structured_output.application;
