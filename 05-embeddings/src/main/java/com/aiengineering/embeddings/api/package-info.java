/**
 * HTTP layer: request and response shapes only. It calls the application layer and never the infrastructure. The access key, the rate limit
 * and the error mapping (400 for bad input, 502 for an upstream failure) come from {@code 00-lab-guards}.
 */
package com.aiengineering.embeddings.api;
