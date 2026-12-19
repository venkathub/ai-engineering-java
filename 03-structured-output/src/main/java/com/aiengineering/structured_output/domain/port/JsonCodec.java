package com.aiengineering.structured_output.domain.port;

import com.aiengineering.structured_output.domain.model.UnparseableOutput;

/** Parses model text into a type, with the same converter the structured call uses. Throws {@link UnparseableOutput} with a short reason. */
public interface JsonCodec {
    <T> T read(String json, Class<T> type);
}
