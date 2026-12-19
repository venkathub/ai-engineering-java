package com.aiengineering.llm.config;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Reads the two list-like settings the same way everywhere: a blank file path means "not saved"; a CSV becomes a clean list. */
final class Settings {
    private Settings() {}

    static Path statePath(String file) {
        return file == null || file.isBlank() ? null : Path.of(file.strip());
    }

    static List<String> split(String csv) {
        return csv == null ? List.of() : Arrays.stream(csv.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }
}
