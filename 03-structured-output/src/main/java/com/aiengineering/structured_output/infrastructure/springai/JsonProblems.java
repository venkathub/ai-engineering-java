package com.aiengineering.structured_output.infrastructure.springai;

import com.aiengineering.structured_output.domain.model.UnparseableOutput;

/** Tells "the model's JSON was bad" apart from "the call failed". Only the first is retryable with feedback. */
final class JsonProblems {
    private JsonProblems() {}

    static RuntimeException translate(RuntimeException e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            String cls = t.getClass().getName();
            if (cls.startsWith("tools.jackson") || cls.startsWith("com.fasterxml.jackson")) return new UnparseableOutput(shortReason(t));
        }
        return e;
    }

    /** First line only, cut to 200 characters: parser messages can quote the whole reply. */
    static String shortReason(Throwable t) {
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        int nl = m.indexOf('\n');
        if (nl >= 0) m = m.substring(0, nl);
        return m.length() > 200 ? m.substring(0, 200) + "..." : m;
    }
}
