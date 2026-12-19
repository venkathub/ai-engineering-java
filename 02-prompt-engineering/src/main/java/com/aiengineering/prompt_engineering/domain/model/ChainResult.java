package com.aiengineering.prompt_engineering.domain.model;

import java.util.List;

/**
 * A prompt CHAIN: the output of one call becomes the input of the next. {@code steps} shows every link so the hand-over is visible; {@code usage} is the
 * total over all calls (a chain always costs more than one call, in tokens and in time). {@code mode} is how the last step shaped its reply.
 */
public record ChainResult(List<ChainStep> steps, String label, Usage usage, String mode) {}
