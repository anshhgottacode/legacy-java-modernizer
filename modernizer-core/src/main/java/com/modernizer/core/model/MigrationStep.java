package com.modernizer.core.model;

import java.util.List;

/**
 * Individual dependency-ordered migration step produced by the planner.
 */
public record MigrationStep(
        int order,
        String title,
        StepStrategy strategy,
        String targetRecipeOrPrompt,
        List<String> targetFiles
) {
    public MigrationStep {
        targetFiles = targetFiles == null ? List.of() : List.copyOf(targetFiles);
    }
}
